import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { api, query, type Baseline, type CadreRequest } from '../api';
import { Decide, WorkflowTrail } from '../components/Decide';
import { useI18n } from '../i18n';
import { showDate, showTime, today, useCan, useRefs, useSave, useSnapshot } from '../lib';
import { AreaField, Button, Documents, Empty, Facts, FormDialog, Issues, Loading, Page, SelectField, StatusBadge, TextField } from '../ui';

export default function CadreRequestPage() {
  const { id } = useParams();
  const request = useQuery({ queryKey: ['cadre-request', id], queryFn: () => api.get<CadreRequest>('/cadre/requests/' + id), enabled: id !== 'new' });
  if (id === 'new') return <Form key="new" />;
  if (request.isPending) return <Loading />;
  if (request.isError) return <Empty>{request.error.message}</Empty>;
  return <Saved key={request.data.id} r={request.data} />;
}

function Saved({ r }: { r: CadreRequest }) {
  const { t } = useI18n();
  const can = useCan();
  const navigate = useNavigate();
  const editable = can('CADRE_EDIT') && (r.status === 'DRAFT' || r.status === 'RETURNED');
  const [editing, setEditing] = useState(false);
  const [discarding, setDiscarding] = useState(false);
  const path = '/cadre/requests/' + r.id;
  const submit = useSave(() => api.post(path + '/submit'), `${r.requestNo} was submitted for approval.`);
  const discard = useSave(() => api.del(path), 'Request discarded.', () => navigate('/cadre?tab=requests'));
  const upload = useSave((file: File) => { const d = new FormData(); d.append('file', file); return api.post(path + '/attachments', d); });
  const removeFile = useSave((id: number) => api.del(`${path}/attachments/${id}`));
  if (editing) return <Form r={r} onDone={() => setEditing(false)} />;
  const below = r.newCount < r.filled;
  return (
    <Page title={r.requestNo} actions={<>
      <Link to="/cadre?tab=requests" className="link mr-2">{t('Change requests')}</Link>
      {editable && <>
        <Button look="danger" onClick={() => setDiscarding(true)}>{t('Discard')}</Button>
        <Button onClick={() => setEditing(true)}>{t('Edit')}</Button>
        <Button look="primary" disabled={submit.isPending || r.issues.length > 0 || r.attachments.length === 0} onClick={() => submit.mutate(undefined)}>{t('Submit for approval')}</Button>
      </>}
      {r.status === 'SUBMITTED' && <Decide base={path} process="CADRE_REQUEST" subjectId={r.id} blocked={r.issues.length > 0} />}
    </>}>
      <Issues list={r.issues} />
      {editable && r.attachments.length === 0 && <p className="rounded-lg bg-navy-tint px-4 py-2.5 text-navy-deep">Attach the circular or Commission decision, then submit the request.</p>}
      {below && r.exceptionReason && <p className="rounded-lg bg-amber-tint px-4 py-2.5 text-amber-ink"><b>Exception:</b> this goes below the {r.filled} filled posts. {r.exceptionReason}</p>}
      {r.decisionRemarks && <p className="rounded-lg bg-amber-tint px-4 py-2.5"><b>{r.decidedBy}:</b> {r.decisionRemarks}</p>}
      <div className="grid items-start gap-4 lg:grid-cols-2">
        <section className="card space-y-5 p-5">
          <div className="flex flex-wrap items-start justify-between gap-3"><h2 className="text-lg font-bold">{r.line}</h2><StatusBadge status={r.status} /></div>
          <p className="text-3xl font-bold tracking-tight">{r.oldCount} <span className="text-ink-2" aria-label="to">→</span> {r.newCount} <span className="text-base font-semibold text-ink-2">approved posts</span></p>
          <Facts rows={[
            [t('Effective date'), showDate(r.effectiveDate)], ['Filled on that date', String(r.filled)],
            ...(r.newCount < r.oldCount ? [['Surplus posts', r.reductionAction === 'FROZEN' ? 'Frozen' : 'Abolished'] as [string, string]] : []),
            [t('Approving authority'), r.approvingAuthority], [t('Reference no.'), r.referenceNo], [t('Reason'), r.reason],
          ]} />
        </section>
        <section className="card space-y-5 p-5">
          <Documents list={r.attachments} base={path + '/attachments'} busy={upload.isPending} onUpload={editable ? upload.mutate : undefined} onRemove={editable ? removeFile.mutate : undefined} />
          <Facts rows={[['Prepared', `${r.createdBy}, ${showTime(r.createdAt)}`], [t('Submitted'), r.submittedAt && `${r.submittedBy}, ${showTime(r.submittedAt)}`], ['Decided', r.decidedAt && `${r.decidedBy}, ${showTime(r.decidedAt)}`]]} />
        </section>
      </div>
      {r.status !== 'DRAFT' && <WorkflowTrail process="CADRE_REQUEST" subjectId={r.id} />}
      {discarding && <FormDialog title={`${t('Discard')} ${r.requestNo}?`} onClose={() => setDiscarding(false)} onSubmit={() => discard.mutate(undefined)} action={t('Discard')}><p>The approved cadre stays at {r.oldCount}.</p></FormDialog>}
    </Page>
  );
}

function Form({ r, onDone }: { r?: CadreRequest; onDone?: () => void }) {
  const { t, nm } = useI18n();
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const designations = useRefs('designations').data ?? [], grades = useRefs('grades').data ?? [];
  const [f, setF] = useState({
    designationId: String(r?.designationId ?? params.get('designation') ?? ''), gradeId: String(r?.gradeId ?? ''), unitId: String(r?.unitId ?? params.get('unit') ?? ''),
    newCount: r ? String(r.newCount) : '', effectiveDate: r?.effectiveDate ?? today(), approvingAuthority: r?.approvingAuthority ?? '', referenceNo: r?.referenceNo ?? '',
    reason: r?.reason ?? '', reductionAction: r?.reductionAction ?? 'FROZEN', exceptionReason: r?.exceptionReason ?? '',
  });
  const units = useSnapshot(f.effectiveDate || today()).data?.units ?? [];
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });
  const chosen = f.designationId && f.gradeId && f.unitId && f.effectiveDate;
  const line = query({ designationId: f.designationId, gradeId: f.gradeId, unitId: f.unitId, date: f.effectiveDate });
  const base = useQuery({ queryKey: ['baseline', line], queryFn: () => api.get<Baseline>('/cadre/baseline' + line), enabled: !!chosen });
  const b = chosen ? base.data : undefined;
  const count = f.newCount === '' ? null : Number(f.newCount);
  const reduces = b && count !== null && count < b.approved;
  const belowFilled = b && count !== null && count < b.filled;
  const save = useSave(() => {
    const body = { ...f, designationId: Number(f.designationId), gradeId: Number(f.gradeId), unitId: Number(f.unitId), newCount: count, exceptionReason: belowFilled ? f.exceptionReason : null };
    return r ? api.put<CadreRequest>('/cadre/requests/' + r.id, body) : api.post<CadreRequest>('/cadre/requests', body);
  }, 'Request saved as a draft.', (saved) => (onDone ? onDone() : navigate('/cadre/requests/' + saved.id, { replace: true })));

  return (
    <Page title={r ? `${t('Edit')} ${r.requestNo}` : t('New cadre change')}>
      <form onSubmit={(e) => { e.preventDefault(); save.mutate(undefined); }} className="card max-w-3xl space-y-5 p-5">
        <div className="grid gap-4 sm:grid-cols-2">
          <SelectField label={t('Designation')} required value={f.designationId} onChange={set('designationId')}><option value="" disabled>Choose a designation</option>{designations.filter((d) => d.active || String(d.id) === f.designationId).map((d) => <option key={d.id} value={d.id}>{nm(d)}</option>)}</SelectField>
          <SelectField label={t('Grade')} required value={f.gradeId} onChange={set('gradeId')}><option value="" disabled>Choose a grade</option>{grades.filter((d) => d.active || String(d.id) === f.gradeId).map((d) => <option key={d.id} value={d.id}>{nm(d)}</option>)}</SelectField>
          <SelectField label={t('Unit')} required value={f.unitId} onChange={set('unitId')}><option value="" disabled>Choose a unit</option>{units.map((u) => <option key={u.id} value={u.id}>{nm(u)}</option>)}</SelectField>
          <TextField label={t('Effective date')} type="date" required value={f.effectiveDate} onChange={set('effectiveDate')} />
        </div>
        {designations.length === 0 && <p>No designations exist yet. <Link className="link" to="/reference?list=designations">Add them in the reference data</Link></p>}
        {b && (
          <dl className="grid grid-cols-2 gap-3 rounded-xl bg-canvas p-4 sm:grid-cols-4">
            {[['Approved now', b.approved], ['Filled', b.filled], ['Vacant', Math.max(0, b.approved - b.filled)], ['Frozen', b.frozenPosts]].map(([k, v]) => <div key={k}><dt className="text-ink-2">{k}</dt><dd className="text-xl font-bold">{v}</dd></div>)}
          </dl>
        )}
        {b?.laterChange && <Issues list={[`This cadre already has a change that takes effect on ${b.laterChange}. Choose that date or a later one.`]} />}
        <TextField label="New approved number" type="number" required min={0} max={5000} step={1} wrap="max-w-56" value={f.newCount} onChange={set('newCount')}
          hint={b && count !== null && count !== b.approved ? (reduces ? `${b.approved - count} fewer than now` : `${count - b.approved} more than now; vacant posts are created on approval`) : undefined} />
        {reduces && (
          <SelectField label="Posts no longer approved" wrap="max-w-sm" value={f.reductionAction} onChange={set('reductionAction')} hint="Only vacant posts are affected">
            <option value="FROZEN">Freeze: can be reinstated later</option><option value="ABOLISHED">Abolish: removed for good</option>
          </SelectField>
        )}
        {belowFilled && <AreaField label="Reason for the exception" maxLength={2000} hint={`${b.filled} filled now. Going below that needs an authorized exception.`} value={f.exceptionReason} onChange={set('exceptionReason')} />}
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField label={t('Approving authority')} required maxLength={200} value={f.approvingAuthority} onChange={set('approvingAuthority')} />
          <TextField label={t('Reference no.')} required maxLength={120} hint="Circular or Commission decision" value={f.referenceNo} onChange={set('referenceNo')} />
        </div>
        <AreaField label={t('Reason')} maxLength={2000} value={f.reason} onChange={set('reason')} />
        <div className="flex gap-2">
          <Button type="submit" look="primary" disabled={save.isPending}>{t('Save draft')}</Button>
          <Button onClick={() => (onDone ? onDone() : navigate(-1))}>{t('Cancel')}</Button>
        </div>
        <p className="text-ink-2">After saving, attach the approval document and submit the request.</p>
      </form>
    </Page>
  );
}
