import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { api, type Scheme, type SchemeStatus } from '../../api';
import { Decide, WorkflowTrail } from '../../components/Decide';
import { useI18n } from '../../i18n';
import { showDate, showTime, useCan, useRefs, useSave } from '../../lib';
import { AreaField, Badge, Button, Documents, Empty, Facts, FormDialog, Issues, Loading, Page, SelectField, Tabs, TextField } from '../../ui';

const tone: Record<SchemeStatus, 'grey' | 'blue' | 'amber' | 'green' | 'red'> = {
  DRAFT: 'grey', SUBMITTED: 'blue', RETURNED: 'amber', REJECTED: 'red', APPROVED: 'green', SUPERSEDED: 'grey', WITHDRAWN: 'grey',
};
const label: Record<SchemeStatus, string> = {
  DRAFT: 'Draft', SUBMITTED: 'Waiting for approval', RETURNED: 'Returned', REJECTED: 'Rejected', APPROVED: 'In force', SUPERSEDED: 'Superseded', WITHDRAWN: 'Discarded',
};
export const SchemeBadge = ({ status }: { status: SchemeStatus }) => {
  const { t } = useI18n();
  return <Badge tone={tone[status]}>{t(label[status])}</Badge>;
};

export default function Schemes() {
  const { t } = useI18n();
  const can = useCan();
  const [params] = useSearchParams();
  const [tab, setTab] = useState<'force' | 'all'>('force');
  const list = useQuery({ queryKey: ['schemes'], queryFn: () => api.get<Scheme[]>('/recruitment/schemes') });
  const [adding, setAdding] = useState(params.get('new') === '1' && can('RECRUITMENT_MANAGE'));
  if (adding) return <SchemeForm onDone={() => setAdding(false)} designationId={params.get('designation') ?? ''} gradeId={params.get('grade') ?? ''} />;
  const rows = (list.data ?? []).filter((s) => tab === 'all' || !['SUPERSEDED', 'WITHDRAWN', 'REJECTED'].includes(s.status));
  return (
    <Page title={t('Schemes of recruitment')} actions={<>
      <Link to="/recruitment" className="link mr-2">{t('Recruitment')}</Link>
      {can('RECRUITMENT_MANAGE') && <Button look="primary" onClick={() => setAdding(true)}><Plus className="size-4" /> {t('Record a scheme')}</Button>}
    </>}>
      <p className="max-w-3xl text-ink-2">
        {t('A scheme of recruitment (SOR) sets the qualifications, experience and method of selection for a designation. Record each approved scheme here with its signed copy. A post can be advertised only when its designation has a scheme in force; recording a newer scheme replaces the old one when it is approved.')}
      </p>
      <Tabs tabs={[['force', t('In force and in progress')], ['all', t('All schemes')]]} value={tab} onChange={setTab} />
      <div className="card overflow-x-auto">
        {list.isPending ? <Loading /> : list.isError ? <Empty>{list.error.message}</Empty> : rows.length === 0 ? <Empty>{t('No schemes of recruitment are recorded yet.')}</Empty> : (
          <table className="w-full">
            <thead><tr>
              <th className="th">{t('SOR no.')}</th><th className="th">{t('Title')}</th><th className="th">{t('Designation')}</th>
              <th className="th">{t('Reference no.')}</th><th className="th">{t('Effective from')}</th><th className="th">{t('Status')}</th>
            </tr></thead>
            <tbody>
              {rows.map((s) => (
                <tr key={s.id} className="hover:bg-canvas">
                  <td className="td whitespace-nowrap"><Link className="link" to={`/recruitment/schemes/${s.id}`}>{s.sorNo}</Link></td>
                  <td className="td">{s.title}</td>
                  <td className="td">{s.designation}{s.grade && <span className="block text-[12.5px] text-ink-2">{s.grade}</span>}</td>
                  <td className="td">{s.referenceNo}</td>
                  <td className="td whitespace-nowrap">{showDate(s.effectiveFrom)}</td>
                  <td className="td"><SchemeBadge status={s.status} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </Page>
  );
}

export function SchemePage() {
  const { id } = useParams();
  const scheme = useQuery({ queryKey: ['scheme', id], queryFn: () => api.get<Scheme>('/recruitment/schemes/' + id) });
  if (scheme.isPending) return <Loading />;
  if (scheme.isError) return <Empty>{scheme.error.message}</Empty>;
  return <Saved key={scheme.data.id} s={scheme.data} />;
}

function Saved({ s }: { s: Scheme }) {
  const { t } = useI18n();
  const can = useCan();
  const navigate = useNavigate();
  const editable = can('RECRUITMENT_MANAGE') && (s.status === 'DRAFT' || s.status === 'RETURNED');
  const [editing, setEditing] = useState(false);
  const [discarding, setDiscarding] = useState(false);
  const [reason, setReason] = useState('');
  const path = '/recruitment/schemes/' + s.id;
  const submit = useSave(() => api.post(path + '/submit'), `${s.sorNo} was submitted for approval.`);
  const discard = useSave(() => api.post(path + '/discard', { reason }), 'Scheme discarded.', () => navigate('/recruitment/schemes'));
  const upload = useSave((file: File) => { const d = new FormData(); d.append('file', file); return api.post(path + '/documents', d); }, 'Document attached.');
  const removeFile = useSave((fileId: number) => api.del(`${path}/documents/${fileId}`), 'Document removed.');
  if (editing) return <SchemeForm s={s} onDone={() => setEditing(false)} />;
  return (
    <Page title={`${s.sorNo}: ${s.title}`} actions={<>
      <Link to="/recruitment/schemes" className="link mr-2">{t('All schemes')}</Link>
      {editable && <>
        <Button look="danger" onClick={() => setDiscarding(true)}>{t('Discard')}</Button>
        <Button onClick={() => setEditing(true)}>{t('Edit')}</Button>
        <Button look="primary" disabled={submit.isPending || s.issues.length > 0} onClick={() => submit.mutate(undefined)}>{t('Submit for approval')}</Button>
      </>}
      {s.status === 'SUBMITTED' && <Decide base={path} process="SCHEME_OF_RECRUITMENT" subjectId={s.id} blocked={s.issues.length > 0} />}
    </>}>
      {editable && <Issues list={s.issues} />}
      {s.decisionRemarks && <p className="rounded-lg bg-amber-tint px-4 py-2.5"><b>{s.decidedBy}:</b> {s.decisionRemarks}</p>}
      {s.status === 'SUPERSEDED' && <p className="rounded-lg bg-canvas px-4 py-2.5 text-ink-2">{t('Replaced by')} {s.supersededByNo} {t('on')} {showTime(s.supersededAt)}.</p>}
      <div className="grid items-start gap-4 lg:grid-cols-2">
        <section className="card space-y-4 p-5">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div><h2 className="text-lg font-bold">{s.designation}{s.grade ? `, ${s.grade}` : ''}</h2></div>
            <SchemeBadge status={s.status} />
          </div>
          <Facts rows={[
            [t('Reference no.'), s.referenceNo], [t('Approved by'), s.approvingBody], [t('Effective from'), showDate(s.effectiveFrom)],
            ['Prepared', `${s.createdBy}, ${showTime(s.createdAt)}`],
            [t('Submitted'), s.submittedAt && `${s.submittedBy}, ${showTime(s.submittedAt)}`],
            ['Decided', s.decidedAt && `${s.decidedBy}, ${showTime(s.decidedAt)}`],
          ]} />
          {s.summary && <div><h3 className="font-semibold text-navy-deep">{t('Qualifications, experience and method of selection')}</h3><p className="whitespace-pre-line">{s.summary}</p></div>}
        </section>
        <section className="card space-y-4 p-5">
          <Documents list={s.documents.map((d) => ({ ...d, contentType: '' }))} base={path + '/documents'} busy={upload.isPending}
            onUpload={editable ? upload.mutate : undefined} onRemove={editable ? removeFile.mutate : undefined} />
        </section>
      </div>
      {s.status !== 'DRAFT' && <WorkflowTrail process="SCHEME_OF_RECRUITMENT" subjectId={s.id} />}
      {discarding && (
        <FormDialog title={`${t('Discard')} ${s.sorNo}?`} onClose={() => setDiscarding(false)} onSubmit={() => discard.mutate(undefined)} busy={discard.isPending} action={t('Discard')}>
          <p>{t('The scheme is kept in the records as discarded and cannot be used.')}</p>
          <AreaField label={`${t('Reason')} (${t('optional')})`} maxLength={2000} value={reason} onChange={(e) => setReason(e.target.value)} />
        </FormDialog>
      )}
    </Page>
  );
}

function SchemeForm({ s, onDone, designationId = '', gradeId = '' }: { s?: Scheme; onDone: () => void; designationId?: string; gradeId?: string }) {
  const { t, nm } = useI18n();
  const navigate = useNavigate();
  const designations = useRefs('designations').data ?? [], grades = useRefs('grades').data ?? [];
  const [f, setF] = useState({
    title: s?.title ?? '', designationId: String(s?.designationId ?? designationId), gradeId: String(s?.gradeId ?? gradeId),
    referenceNo: s?.referenceNo ?? '', approvingBody: s?.approvingBody ?? '', effectiveFrom: s?.effectiveFrom ?? '', summary: s?.summary ?? '',
  });
  const preset = !s && designationId ? designations.find((d) => String(d.id) === designationId)?.nameEn : undefined;
  useEffect(() => { if (preset) setF((x) => (x.title ? x : { ...x, title: `${t('Scheme of recruitment')}: ${preset}` })); }, [preset, t]);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });
  const save = useSave(() => {
    const body = { ...f, designationId: Number(f.designationId) || null, gradeId: f.gradeId ? Number(f.gradeId) : null };
    return s ? api.put<Scheme>('/recruitment/schemes/' + s.id, body) : api.post<Scheme>('/recruitment/schemes', body);
  }, 'Scheme saved as a draft.', (saved) => (s ? onDone() : navigate('/recruitment/schemes/' + saved.id, { replace: true })));
  const chooseDesignation = (e: { target: { value: string } }) => {
    const d = designations.find((x) => String(x.id) === e.target.value);
    setF({ ...f, designationId: e.target.value, title: f.title || (d ? `${t('Scheme of recruitment')}: ${d.nameEn}` : '') });
  };
  return (
    <Page title={s ? `${t('Edit')} ${s.sorNo}` : t('Record a scheme of recruitment')}>
      <form onSubmit={(e) => { e.preventDefault(); save.mutate(undefined); }} className="card max-w-4xl space-y-5 p-5">
        <div className="grid gap-4 sm:grid-cols-2">
          <SelectField label={t('Designation')} required value={f.designationId} onChange={chooseDesignation}>
            <option value="" disabled>{t('Choose a designation')}</option>
            {designations.filter((d) => d.active || String(d.id) === f.designationId).map((d) => <option key={d.id} value={d.id}>{nm(d)}</option>)}
          </SelectField>
          <SelectField label={`${t('Grade')} (${t('optional')})`} value={f.gradeId} onChange={set('gradeId')} hint={t('Leave empty if the scheme covers every grade of the designation')}>
            <option value="">—</option>
            {grades.filter((d) => d.active || String(d.id) === f.gradeId).map((d) => <option key={d.id} value={d.id}>{nm(d)}</option>)}
          </SelectField>
        </div>
        <TextField label={t('Title')} required maxLength={200} value={f.title} onChange={set('title')} />
        <div className="grid gap-4 sm:grid-cols-3">
          <TextField label={t('Reference no.')} required maxLength={100} value={f.referenceNo} onChange={set('referenceNo')} hint={t('Circular or letter number')} />
          <TextField label={t('Approved by')} required maxLength={200} value={f.approvingBody} onChange={set('approvingBody')} hint={t('For example, the Public Service Commission')} />
          <TextField label={t('Effective from')} type="date" required value={f.effectiveFrom} onChange={set('effectiveFrom')} />
        </div>
        <AreaField label={t('Qualifications, experience and method of selection')} required rows={8} maxLength={20000} value={f.summary} onChange={set('summary')}
          hint={t('Copied into job adverts for this designation')} />
        <div className="flex justify-end gap-2">
          <Button onClick={onDone}>{t('Cancel')}</Button>
          <Button type="submit" look="primary" disabled={save.isPending}>{t('Save draft')}</Button>
        </div>
      </form>
    </Page>
  );
}
