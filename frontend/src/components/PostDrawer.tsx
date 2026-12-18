import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { api, type Employee, type EndReason, type ItemInput, type Movement, type Occupancy, type Post, type PostDetail, type Snapshot } from '../api';
import { useI18n } from '../i18n';
import { byId, showDate, today, useCan, useRefs, useSave, words } from '../lib';
import { MoveTo, period } from '../pages/org/drawers';
import { AreaField, Badge, Button, CoverageBadge, Dialog, Facts, FormDialog, SelectField, TextField } from '../ui';

export function PostDrawer({ id, data, inDraft, onClose, onPropose }: {
  id: number; data: Snapshot; inDraft: boolean; onClose: () => void; onPropose?: (items: ItemInput[], options?: { onSuccess?: () => void }) => void;
}) {
  const { t, nm } = useI18n();
  const can = useCan();
  const post = data.posts.find((p) => p.id === id);
  const detail = useQuery({ queryKey: ['post', id], queryFn: () => api.get<PostDetail>('/posts/' + id) });
  const units = byId(data.units), posts = byId(data.posts), designations = byId(data.designations), grades = byId(useRefs('grades').data);
  const [recording, setRecording] = useState(false);
  const [ending, setEnding] = useState<Occupancy | null>(null);
  if (!post) return null;
  if (recording) return <PostingDialog post={post} onClose={() => setRecording(false)} />;
  if (ending) return <EndDialog occupancy={ending} onClose={() => setEnding(null)} />;

  const label = (p: Post) => `${p.postNo} ${nm(designations.get(p.designationId))}, ${nm(units.get(p.unitId))}`;
  // The chain of command upwards from this post.
  const chain: Post[] = [];
  for (let p = posts.get(post.reportsToId ?? -1); p && !chain.includes(p) && p.id !== id; p = posts.get(p.reportsToId ?? -1)) chain.push(p);
  const reports = data.posts.filter((p) => p.reportsToId === id);
  // Recording people is about official posts, so it is hidden while a draft is laid over the chart.
  const people = can('ESTABLISHMENT_EDIT') && !inDraft;

  return (
    <Dialog side title={`${post.postNo} · ${nm(designations.get(post.designationId))}`} onClose={onClose}>
      <div className="space-y-6">
        <div className="flex flex-wrap gap-2"><CoverageBadge coverage={post.coverage} />{post.change && <Badge tone="amber">{post.change === 'MOVED' ? 'Moved' : 'Reporting line changed'} in this draft</Badge>}</div>
        <Facts rows={[
          [t('Unit'), nm(units.get(post.unitId))], [t('Grade'), nm(grades.get(post.gradeId))],
          [t('Holder'), post.holders.length > 0 && <ul>{post.holders.map((h) => <li key={h.occupancyId}>{h.name} ({h.employeeNo}), {words(h.movement).toLowerCase()} {h.lastDay ? `until ${showDate(h.lastDay)}` : `since ${showDate(h.from)}`}</li>)}</ul>],
          [t('Reports to'), chain.length > 0 && <ol>{chain.map((p, i) => <li key={p.id} style={{ paddingLeft: i * 12 }}>{i > 0 && '↳ '}{label(p)}</li>)}</ol>],
          ['Supervises', reports.length > 0 && reports.map((p) => p.postNo).join(', ')],
        ]} />
        {people && post.status !== 'ABOLISHED' && <Button look="primary" onClick={() => setRecording(true)}>{t('Record posting')}</Button>}
        {onPropose && post.status === 'ACTIVE' && (
          <div className="space-y-3 rounded-xl bg-canvas p-4">
            <MoveTo label="Move to unit" value={post.unitId} options={data.units.filter((u) => u.active).map((u) => ({ id: u.id, label: nm(u) }))}
              onMove={(to) => onPropose([{ type: 'MOVE_POST', targetId: id, toId: to }], { onSuccess: onClose })} />
            <MoveTo label={t('Reports to')} none="Nobody" value={post.reportsToId} options={data.posts.filter((p) => p.id !== id).map((p) => ({ id: p.id, label: label(p) }))}
              onMove={(to) => onPropose([{ type: 'SET_REPORTING', targetId: id, toId: to }], { onSuccess: onClose })} />
          </div>
        )}
        <div>
          <h3 className="mb-2 font-bold">Who has held this post</h3>
          <ol className="space-y-3">
            {detail.data?.occupancies.map((o) => (
              <li key={o.id} className="border-l-2 border-gold-pill pl-3">
                <div className="flex items-start justify-between gap-2">
                  <p className="font-semibold">{o.employeeName} <span className="font-normal text-ink-2">{o.employeeNo}</span></p>
                  {people && o.canEnd && <Button look="quiet" className="!px-2 !py-0" onClick={() => setEnding(o)}>{t('End posting')}</Button>}
                </div>
                <p>{words(o.movement)}, {period(o.from, o.lastDay, false)}{o.endReason && `, ended by ${words(o.endReason).toLowerCase()}`}</p>
                <p className="text-ink-2">{o.authority}{o.referenceNo && `, ${o.referenceNo}`}. Recorded by {o.recordedBy}.</p>
                {o.exceptionReason && <p className="text-red-ink">Exception: {o.exceptionReason}</p>}
              </li>
            ))}
            {detail.data?.occupancies.length === 0 && <li className="text-ink-2">Nobody yet.</li>}
          </ol>
        </div>
        <div>
          <h3 className="mb-2 font-bold">History of the post</h3>
          <ol className="space-y-2">
            {detail.data?.versions.map((v, i) => (
              <li key={i} className={`border-l-2 border-gold-pill pl-3 ${v.replacedSameDay ? 'text-ink-2' : ''}`}>
                <p className="font-semibold">{nm(units.get(v.unitId)) || 'A unit no longer shown'}{v.status !== 'ACTIVE' && ` (${v.status.toLowerCase()})`}</p>
                <p className="text-ink-2">{period(v.from, v.lastDay, v.replacedSameDay)}{v.reportsTo && `, reports to ${v.reportsTo}`}. {v.source}, {v.recordedBy}</p>
              </li>
            ))}
          </ol>
        </div>
      </div>
    </Dialog>
  );
}

const movements: [Movement, string][] = [
  ['APPOINTMENT', 'Appointment: first permanent post'], ['TRANSFER', 'Transfer from another post'], ['PROMOTION', 'Promotion from another post'],
  ['ACTING', 'Acting appointment'], ['ATTACHMENT', 'Attachment'], ['TEMPORARY_COVER', 'Temporary cover'],
];

function PostingDialog({ post, onClose }: { post: Post; onClose: () => void }) {
  const { t } = useI18n();
  const can = useCan();
  const employees = useQuery({ queryKey: ['employees'], queryFn: () => api.get<Employee[]>('/employees') });
  const [who, setWho] = useState('');
  const [f, setF] = useState({ type: 'APPOINTMENT' as Movement, effectiveFrom: today(), lastDay: '', authority: '', referenceNo: '', remarks: '', exceptionReason: '' });
  const option = (e: Employee) => `${e.employeeNo} · ${e.nameWithInitials}`;
  const employee = employees.data?.find((e) => option(e) === who);
  const save = useSave(() => api.post(`/posts/${post.id}/occupancies`, { ...f, employeeId: employee!.id, lastDay: f.lastDay || null }), 'Posting recorded.', onClose);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });
  return (
    <FormDialog wide title={`${t('Record posting')}: ${post.postNo}`} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending || !employee}>
      <div className="grid gap-4 sm:grid-cols-2">
        <SelectField label="Kind" value={f.type} onChange={set('type')}>{movements.map(([k, l]) => <option key={k} value={k}>{l}</option>)}</SelectField>
        <TextField label={t('Employee')} required list="employees" placeholder="Type a number or name" value={who} onChange={(e) => setWho(e.target.value)}
          hint={employee ? (employee.currentPostNo ? `Now in post ${employee.currentPostNo}` : 'Holds no post now') : 'Choose from the list'} />
        <datalist id="employees">{employees.data?.filter((e) => e.active).map((e) => <option key={e.id} value={option(e)} />)}</datalist>
        <TextField label="First day" type="date" required value={f.effectiveFrom} onChange={set('effectiveFrom')} />
        <TextField label="Last day" type="date" min={f.effectiveFrom} hint="If known: retirement, end of contract, secondment or cover" value={f.lastDay} onChange={set('lastDay')} />
        <TextField label={t('Approving authority')} required maxLength={200} value={f.authority} onChange={set('authority')} />
        <TextField label={t('Reference no.')} maxLength={120} value={f.referenceNo} onChange={set('referenceNo')} />
        <AreaField label={t('Remarks')} wrap="sm:col-span-2" rows={2} maxLength={2000} value={f.remarks} onChange={set('remarks')} />
        {can('ESTABLISHMENT_EXCEPTION') && <AreaField label="Reason for an exception" wrap="sm:col-span-2" rows={2} maxLength={2000} hint="Only if this goes beyond the approved cadre" value={f.exceptionReason} onChange={set('exceptionReason')} />}
      </div>
    </FormDialog>
  );
}

const reasons: EndReason[] = ['RETIREMENT', 'RESIGNATION', 'END_OF_CONTRACT', 'END_OF_SECONDMENT', 'TERMINATION', 'DEATH', 'END_OF_COVER', 'OTHER'];

function EndDialog({ occupancy, onClose }: { occupancy: Occupancy; onClose: () => void }) {
  const { t } = useI18n();
  const [f, setF] = useState({ lastDay: occupancy.lastDay ?? today(), reason: (occupancy.basis === 'PERMANENT' ? 'RETIREMENT' : 'END_OF_COVER') as EndReason, remarks: '' });
  const save = useSave(() => api.post(`/occupancies/${occupancy.id}/end`, f), 'End of the posting recorded.', onClose);
  return (
    <FormDialog title={`${t('End posting')}: ${occupancy.employeeName}`} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <p className="text-ink-2">For a transfer or promotion, record the new posting instead. It ends this one.</p>
      <TextField label="Last day in the post" type="date" required min={occupancy.from} value={f.lastDay} onChange={(e) => setF({ ...f, lastDay: e.target.value })} />
      <SelectField label={t('Reason')} value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value as EndReason })}>{reasons.map((r) => <option key={r} value={r}>{words(r)}</option>)}</SelectField>
      <AreaField label={t('Remarks')} maxLength={2000} value={f.remarks} onChange={(e) => setF({ ...f, remarks: e.target.value })} />
    </FormDialog>
  );
}
