import { useQuery } from '@tanstack/react-query';
import { CheckCircle2, Circle, CircleDot, CornerUpRight, MinusCircle, XCircle } from 'lucide-react';
import { useState } from 'react';
import { api, query, type TaskStatus, type WorkflowOptions, type WorkflowRound, type WorkflowStatus } from '../api';
import { useI18n } from '../i18n';
import { showTime, useSave } from '../lib';
import { AreaField, Badge, Button, FormDialog, SelectField } from '../ui';

const actions = {
  approve: { label: 'Approve', look: 'primary', done: 'Approval recorded.' },
  return: { label: 'Return for correction', look: 'plain', done: 'Returned for correction.' },
  reject: { label: 'Reject', look: 'danger', done: 'Rejected.' },
} as const;

export const useWorkflowStatus = (process: string, subjectId: number) =>
  useQuery({ queryKey: ['workflow-status', process, subjectId], queryFn: () => api.get<WorkflowStatus>('/workflow/status' + query({ process, subjectId })) });

/**
 * Approve, return, reject or forward a request waiting for approval. The buttons appear only when the approval workflow
 * says the signed-in user can decide the current stage; the server checks it again.
 */
export function Decide({ base, process, subjectId, blocked }: { base: string; process: string; subjectId: number; blocked?: boolean }) {
  const { t } = useI18n();
  const status = useWorkflowStatus(process, subjectId);
  const [action, setAction] = useState<keyof typeof actions | null>(null);
  const [forwarding, setForwarding] = useState(false);
  const [remarks, setRemarks] = useState('');
  const save = useSave((a: keyof typeof actions) => api.post(`${base}/${a}`, { remarks }), action && actions[action].done, () => { setAction(null); setRemarks(''); });
  const s = status.data;
  if (!s) return null;
  return (
    <>
      {!s.canAct && s.note && <span className="self-center text-ink-2">{s.note}</span>}
      {s.canAct && s.actingFor && <span className="self-center text-ink-2">Acting for {s.actingFor}</span>}
      {s.canForward && s.taskId && <Button onClick={() => setForwarding(true)}><CornerUpRight className="size-4" /> Forward</Button>}
      {s.canAct && (['reject', 'return', 'approve'] as const).map((a) => (
        <Button key={a} look={actions[a].look} disabled={a === 'approve' && blocked} onClick={() => setAction(a)}>{t(actions[a].label)}</Button>
      ))}
      {action && (
        <FormDialog title={t(actions[action].label)} onClose={() => setAction(null)} onSubmit={() => save.mutate(action)} busy={save.isPending} action={t(actions[action].label)}>
          <AreaField label={t('Remarks')} required={action !== 'approve'} maxLength={2000} hint={action === 'approve' ? 'Optional' : 'Shown to the officer who prepared it'} value={remarks} onChange={(e) => setRemarks(e.target.value)} />
        </FormDialog>
      )}
      {forwarding && s.taskId && <ForwardDialog taskId={s.taskId} onClose={() => setForwarding(false)} />}
    </>
  );
}

function ForwardDialog({ taskId, onClose }: { taskId: number; onClose: () => void }) {
  const options = useQuery({ queryKey: ['workflow-options'], queryFn: () => api.get<WorkflowOptions>('/workflow/options') });
  const [f, setF] = useState({ to: '', remarks: '' });
  const save = useSave(() => api.post(`/workflow/tasks/${taskId}/forward`, f), 'Forwarded.', onClose);
  return (
    <FormDialog title="Forward for decision" onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action="Forward">
      <p className="text-ink-2">The person you choose decides this stage instead of you. They are notified.</p>
      <SelectField label="Forward to" required value={f.to} onChange={(e) => setF({ ...f, to: e.target.value })}>
        <option value="">Choose a person</option>
        {(options.data?.users ?? []).map((u) => <option key={u.value} value={u.value}>{u.label} ({u.value})</option>)}
      </SelectField>
      <AreaField label="Why" required maxLength={2000} value={f.remarks} onChange={(e) => setF({ ...f, remarks: e.target.value })} />
    </FormDialog>
  );
}

const taskTone: Record<TaskStatus, 'green' | 'amber' | 'red' | 'blue' | 'grey' | 'gold'> = {
  PENDING: 'gold', APPROVED: 'green', RETURNED: 'amber', REJECTED: 'red', FORWARDED: 'blue', CANCELLED: 'grey',
};
const taskLabel: Record<TaskStatus, string> = {
  PENDING: 'Waiting', APPROVED: 'Approved', RETURNED: 'Returned', REJECTED: 'Rejected', FORWARDED: 'Forwarded', CANCELLED: 'Not needed',
};
const roundLabel = { ACTIVE: 'Waiting for approval', APPROVED: 'Approved', REJECTED: 'Rejected', RETURNED: 'Returned for correction', WITHDRAWN: 'Withdrawn' };

/** Where a request is in its approval path, and every decision taken on it, newest round first. */
export function WorkflowTrail({ process, subjectId }: { process: string; subjectId: number }) {
  const status = useWorkflowStatus(process, subjectId);
  if (!status.data || status.data.rounds.length === 0) return null;
  return (
    <section className="card space-y-4 p-4" aria-label="Approval">
      <h2 className="font-bold text-navy-deep">Approval</h2>
      {status.data.rounds.map((r, i) => <Round key={r.id} round={r} number={status.data.rounds.length - i} />)}
    </section>
  );
}

function Round({ round, number }: { round: WorkflowRound; number: number }) {
  return (
    <div className="space-y-2">
      <p className="text-[13px] text-ink-2">
        <span className="font-semibold text-ink">Round {number}: {roundLabel[round.status]}</span> · sent by {round.startedBy}, {showTime(round.startedAt)}
        {round.finishedAt && <> · ended {showTime(round.finishedAt)}</>} · workflow version {round.versionNo}
      </p>
      <ol className="flex flex-wrap items-center gap-2 text-[13px]">
        {round.stages.map((s) => {
          const Icon = s.state === 'DONE' ? CheckCircle2 : s.state === 'CURRENT' ? CircleDot : s.state === 'SKIPPED' ? MinusCircle : s.state === 'NOT_REACHED' ? XCircle : Circle;
          return (
            <li key={s.stageNo} className={`inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 ${s.state === 'CURRENT' ? 'border-gold-bar bg-gold-soft font-semibold' : 'border-rule'} ${s.state === 'SKIPPED' || s.state === 'NOT_REACHED' ? 'text-ink-2 line-through' : ''}`}
              title={s.state === 'SKIPPED' ? 'Not needed for this request' : undefined}>
              <Icon className="size-3.5" aria-hidden /> Stage {s.stageNo}: {s.steps.join(' + ')}
            </li>
          );
        })}
      </ol>
      <ul className="divide-y divide-rule rounded-lg border border-rule">
        {round.tasks.map((t) => (
          <li key={t.id} className="flex flex-wrap items-start gap-x-3 gap-y-1 px-3 py-2 text-[13px]">
            <Badge tone={taskTone[t.status]}>{taskLabel[t.status]}</Badge>
            <div className="min-w-0 flex-1">
              <p className="font-semibold">Stage {t.stageNo}: {t.step}{t.assignedUser && <span className="font-normal text-ink-2"> · forwarded to {t.assignedUser}</span>}</p>
              <p className="text-ink-2">{t.approver}</p>
              {t.status === 'PENDING' && (t.waitingFor.length
                ? <p>Can be decided by: {t.waitingFor.join(', ')}</p>
                : <p className="font-semibold text-red-ink">No one can decide this now. A workflow administrator can forward it.</p>)}
              {t.remarks && <p className="mt-0.5 whitespace-pre-line">“{t.remarks}”</p>}
            </div>
            {t.decidedBy && <span className="text-ink-2">{t.decidedBy}{t.actingFor && ` for ${t.actingFor}`}, {showTime(t.decidedAt)}</span>}
          </li>
        ))}
      </ul>
    </div>
  );
}
