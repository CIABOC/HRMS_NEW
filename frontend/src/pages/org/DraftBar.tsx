import { ChevronDown, ChevronUp, Undo2 } from 'lucide-react';
import { useState } from 'react';
import { api, type ChangeSet } from '../../api';
import { Decide, WorkflowTrail } from '../../components/Decide';
import { useI18n } from '../../i18n';
import { showDate, showTime, useCan, useSave } from '../../lib';
import { AreaField, Button, DateInput, Documents, FormDialog, Issues, StatusBadge, TextField } from '../../ui';

const describe = (i: ChangeSet['items'][number]) => {
  switch (i.type) {
    case 'CREATE_UNIT': return <><b>{i.target}</b>: new unit</>;
    case 'UPDATE_UNIT': return <><b>{i.target}</b>: details changed</>;
    case 'CLOSE_UNIT': return <><b>{i.target}</b>: closed</>;
    case 'SET_REPORTING': return <><b>{i.target}</b>: reports to {i.to} instead of {i.from}</>;
    default: return <><b>{i.target}</b>: from {i.from} to <b>{i.to}</b></>;
  }
};

export function DraftBar({ draft, onClose }: { draft: ChangeSet; onClose: () => void }) {
  const { t } = useI18n();
  const can = useCan();
  const editable = can('ORG_EDIT') && (draft.status === 'DRAFT' || draft.status === 'RETURNED');
  const [f, setF] = useState({ title: draft.title, reason: draft.reason ?? '', referenceNo: draft.referenceNo ?? '' });
  const [list, setList] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [discarding, setDiscarding] = useState(false);
  const path = '/org/change-sets/' + draft.id;

  const details = (effectiveDate = draft.effectiveDate) => ({ ...f, effectiveDate });
  const setDate = useSave((d: string) => api.put<ChangeSet>(path, details(d)));
  const save = useSave(() => api.put<ChangeSet>(path, details()), 'Draft saved. The official structure has not changed.', onClose);
  const submit = useSave(async () => { await api.put(path, details()); return api.post<ChangeSet>(path + '/submit'); }, `${draft.changeNo} was submitted for approval.`, () => setSubmitting(false));
  const undo = useSave((id: number) => api.del<ChangeSet>(`${path}/items/${id}`));
  const discard = useSave(() => api.del(path), 'Draft discarded.', onClose);
  const upload = useSave((file: File) => { const d = new FormData(); d.append('file', file); return api.post(path + '/attachments', d); });
  const removeFile = useSave((id: number) => api.del(`${path}/attachments/${id}`));

  const Chevron = list ? ChevronUp : ChevronDown;
  const documents = <Documents list={draft.attachments} base={path + '/attachments'} busy={upload.isPending} onUpload={editable ? upload.mutate : undefined} onRemove={editable ? removeFile.mutate : undefined} />;

  return (
    <section aria-label="Draft" className="border-b-2 border-amber-line bg-amber-tint/60 px-4 py-3 lg:px-6">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <span className="font-bold">{draft.changeNo}</span>
        <StatusBadge status={draft.status} />
        {editable
          ? <input aria-label={t('Title')} maxLength={200} className="input !w-64 !py-1" value={f.title} onChange={(e) => setF({ ...f, title: e.target.value })} />
          : <span className="font-semibold">{draft.title}</span>}
        <label className="flex items-center gap-2">{t('Effective date')}
          {editable ? <DateInput className="input !w-auto !py-1" value={draft.effectiveDate} onChange={(e) => e.target.value && setDate.mutate(e.target.value)} /> : <b>{showDate(draft.effectiveDate)}</b>}
        </label>
        <button onClick={() => setList(!list)} aria-expanded={list} className="flex items-center gap-1 font-semibold text-amber-ink"><Chevron className="size-4" />{draft.items.length} {draft.items.length === 1 ? 'change' : 'changes'}</button>
        <div className="ml-auto flex flex-wrap gap-2">
          {editable ? <>
            <Button look="danger" onClick={() => setDiscarding(true)}>{t('Discard')}</Button>
            <Button onClick={() => save.mutate(undefined)} disabled={save.isPending}>{t('Save draft')}</Button>
            <Button look="primary" onClick={() => setSubmitting(true)} disabled={draft.items.length === 0 || draft.issues.length > 0}>{t('Submit for approval')}</Button>
          </> : <>
            {draft.status === 'SUBMITTED' && <Decide base={path} process="STRUCTURE_CHANGE" subjectId={draft.id} blocked={draft.issues.length > 0} />}
            <Button onClick={onClose}>{t('Close')}</Button>
          </>}
        </div>
      </div>
      {draft.decisionRemarks && <p className="mt-2"><b>{draft.decidedBy}:</b> {draft.decisionRemarks}</p>}
      {draft.issues.length > 0 && <div className="mt-2"><Issues list={draft.issues} /></div>}
      {list && draft.status !== 'DRAFT' && <div className="mt-2 max-h-72 overflow-y-auto"><WorkflowTrail process="STRUCTURE_CHANGE" subjectId={draft.id} /></div>}
      {list && (
        <div className="mt-2 grid max-h-44 gap-x-8 gap-y-3 overflow-y-auto md:grid-cols-[2fr_1fr]">
          {draft.items.length === 0 ? <p className="text-ink-2">No changes yet. Drag a unit or a position to its new place.</p> : (
            <ul className="space-y-1">
              {draft.items.map((i) => (
                <li key={i.id} className="flex items-start gap-2">
                  {editable && <button onClick={() => undo.mutate(i.id)} disabled={undo.isPending} aria-label={`${t('Undo')}: ${i.target}`} title={t('Undo')} className="rounded p-0.5 text-amber-ink hover:bg-white"><Undo2 className="size-4" /></button>}
                  <span>{describe(i)}</span>
                </li>
              ))}
            </ul>
          )}
          {!editable && (
            <div className="space-y-2">
              <p>Prepared by {draft.createdBy}{draft.submittedAt && `, submitted ${showTime(draft.submittedAt)}`}</p>
              {draft.reason && <p>{t('Reason')}: {draft.reason}</p>}
              {draft.referenceNo && <p>{t('Reference no.')}: {draft.referenceNo}</p>}
              {documents}
            </div>
          )}
        </div>
      )}

      {submitting && (
        <FormDialog title={`${t('Submit for approval')}: ${draft.changeNo}`} onClose={() => setSubmitting(false)} onSubmit={() => submit.mutate(undefined)} busy={submit.isPending} action={t('Submit for approval')}>
          <p>{draft.items.length} {draft.items.length === 1 ? 'change takes' : 'changes take'} effect on {showDate(draft.effectiveDate)} once someone else approves.</p>
          <TextField label={t('Title')} required maxLength={200} value={f.title} onChange={(e) => setF({ ...f, title: e.target.value })} />
          <AreaField label={t('Reason')} required value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} />
          <TextField label={t('Reference no.')} hint="Circular or Commission decision, if there is one" maxLength={120} value={f.referenceNo} onChange={(e) => setF({ ...f, referenceNo: e.target.value })} />
          {documents}
        </FormDialog>
      )}
      {discarding && (
        <FormDialog title={`${t('Discard')} ${draft.changeNo}?`} onClose={() => setDiscarding(false)} onSubmit={() => discard.mutate(undefined)} busy={discard.isPending} action={t('Discard')}>
          <p>All {draft.items.length} changes in this draft are dropped. The official structure stays as it is.</p>
        </FormDialog>
      )}
    </section>
  );
}
