import { useQuery } from '@tanstack/react-query';
import { Copy, Download, ExternalLink, FileText } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { api, type Advert, type ApplicationStatus, type JobApplication, type Post, type Scheme } from '../../api';
import { Decide, WorkflowTrail } from '../../components/Decide';
import { useI18n } from '../../i18n';
import { byId, showDate, showTime, today, useCan, useRefs, useSave, useSnapshot } from '../../lib';
import { AreaField, Button, CoverageBadge, Dialog, Empty, Facts, FormDialog, Issues, Loading, Page, SelectField, TextField, useToast } from '../../ui';
import { AdvertBadge, ApplicationBadge, applicationLabel } from './Recruitment';
import { VacancyBadge } from './Vacancies';

export default function AdvertPage() {
  const { id } = useParams();
  const advert = useQuery({ queryKey: ['advert', id], queryFn: () => api.get<Advert>('/recruitment/adverts/' + id), enabled: id !== 'new' });
  if (id === 'new') return <Form key="new" />;
  if (advert.isPending) return <Loading />;
  if (advert.isError) return <Empty>{advert.error.message}</Empty>;
  return <Saved key={advert.data.id} a={advert.data} />;
}

const publicLink = (a: Advert) => `${window.location.origin}/careers/${a.advertNo}`;

function Saved({ a }: { a: Advert }) {
  const { t } = useI18n();
  const can = useCan();
  const toast = useToast();
  const manage = can('RECRUITMENT_MANAGE');
  const editable = manage && (a.status === 'DRAFT' || a.status === 'RETURNED');
  const [editing, setEditing] = useState(false);
  const [closing, setClosing] = useState<'close' | 'discard' | null>(null);
  const [reason, setReason] = useState('');
  const path = '/recruitment/adverts/' + a.id;
  const submit = useSave(() => api.post(path + '/submit'), `${a.advertNo} was submitted for approval.`);
  const publish = useSave(() => api.post(path + '/publish'), `${a.advertNo} is now on the careers page.`);
  const close = useSave(() => api.post(path + '/' + closing, { reason }), closing === 'discard' ? 'Advert discarded.' : 'Advert closed.', () => setClosing(null));
  if (editing) return <Form a={a} onDone={() => setEditing(false)} />;
  const copy = () => navigator.clipboard?.writeText(publicLink(a)).then(() => toast.ok('Link copied.'), () => undefined);
  return (
    <Page title={`${a.advertNo}: ${a.title}`} actions={<>
      <Link to="/recruitment" className="link mr-2">{t('All adverts')}</Link>
      {editable && <>
        <Button look="danger" onClick={() => setClosing('discard')}>{t('Discard')}</Button>
        <Button onClick={() => setEditing(true)}>{t('Edit')}</Button>
        <Button look="primary" disabled={submit.isPending || a.issues.length > 0} onClick={() => submit.mutate(undefined)}>{t('Submit for approval')}</Button>
      </>}
      {a.status === 'SUBMITTED' && <Decide base={path} process="VACANCY_ADVERT" subjectId={a.id} blocked={a.issues.length > 0} />}
      {manage && a.status === 'APPROVED' && <>
        <Button onClick={() => setClosing('close')}>{t('Withdraw')}</Button>
        <Button look="primary" disabled={publish.isPending || a.issues.length > 0} onClick={() => publish.mutate(undefined)}>{t('Publish on careers page')}</Button>
      </>}
      {manage && a.status === 'PUBLISHED' && <Button look="danger" onClick={() => setClosing('close')}>{t('Close advert')}</Button>}
    </>}>
      <Issues list={a.issues} />
      {a.decisionRemarks && <p className="rounded-lg bg-amber-tint px-4 py-2.5"><b>{a.decidedBy}:</b> {a.decisionRemarks}</p>}
      {a.status === 'PUBLISHED' && (
        <div className="flex flex-wrap items-center gap-3 rounded-lg border border-gold-pill bg-gold-tint px-4 py-3">
          <span className="font-semibold">{a.acceptingApplications ? t('On the careers page, accepting applications until') + ' ' + showDate(a.closingDate) : t('The closing date has passed; applications are no longer accepted.')}</span>
          <code className="rounded bg-white px-2 py-0.5 text-[13px]">{publicLink(a)}</code>
          <Button onClick={copy}><Copy className="size-4" /> {t('Copy link')}</Button>
          <a className="link inline-flex items-center gap-1" href={`/careers/${a.advertNo}`} target="_blank" rel="noreferrer">{t('Open')} <ExternalLink className="size-3.5" /></a>
        </div>
      )}
      <div className="grid items-start gap-4 lg:grid-cols-[1fr_380px]">
        <section className="card space-y-4 p-5">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div><h2 className="text-lg font-bold">{a.title}</h2><p className="text-ink-2">{a.designation}{a.grade ? `, ${a.grade}` : ''}</p></div>
            <AdvertBadge status={a.status} accepting={a.acceptingApplications} />
          </div>
          {[['Duties', a.description], ['Qualifications and experience required', a.requirements], ['Method of selection', a.selectionMethod], ['Salary scale', a.salaryScale]]
            .filter(([, v]) => v).map(([k, v]) => (
              <div key={k}><h3 className="font-semibold text-navy-deep">{t(k!)}</h3><p className="whitespace-pre-line">{v}</p></div>
            ))}
        </section>
        <section className="card space-y-4 p-5">
          <div>
            <h3 className="mb-2 font-semibold">{t('Posts advertised')} ({a.posts.length})</h3>
            <ul className="space-y-1.5">
              {a.posts.map((p) => <li key={p.id} className="flex items-center justify-between gap-2"><span><b>{p.postNo}</b> <span className="text-ink-2">{p.unit}</span></span><CoverageBadge coverage={p.coverage as Post['coverage']} /></li>)}
            </ul>
          </div>
          <Facts rows={[
            [t('Scheme of recruitment'), a.sorId && <Link className="link" to={`/recruitment/schemes/${a.sorId}`}>{a.sorNo}: {a.sorTitle}</Link>],
            [t('Vacancies'), a.vacancies.length > 0 && <span className="flex flex-wrap gap-x-3 gap-y-1">{a.vacancies.map((v) => (
              <span key={v.id} className="inline-flex items-center gap-1.5"><Link className="link" to={`/vacancies/${v.id}`}>{v.vacancyNo}</Link><VacancyBadge status={v.status} /></span>
            ))}</span>],
            [t('Closing date'), showDate(a.closingDate)],
            ['Prepared', `${a.createdBy}, ${showTime(a.createdAt)}`],
            [t('Submitted'), a.submittedAt && `${a.submittedBy}, ${showTime(a.submittedAt)}`],
            ['Decided', a.decidedAt && `${a.decidedBy}, ${showTime(a.decidedAt)}`],
            ['Published', a.publishedAt && `${a.publishedBy}, ${showTime(a.publishedAt)}`],
            ['Closed', a.closedAt && `${a.closedBy}, ${showTime(a.closedAt)}: ${a.closeReason}`],
          ]} />
        </section>
      </div>
      {a.status !== 'DRAFT' && <WorkflowTrail process="VACANCY_ADVERT" subjectId={a.id} />}
      {manage && (a.status === 'PUBLISHED' || a.status === 'CLOSED' || a.applications > 0) && <Applications a={a} />}
      {closing && (
        <FormDialog title={closing === 'discard' ? `${t('Discard')} ${a.advertNo}?` : a.status === 'APPROVED' ? `${t('Withdraw')} ${a.advertNo}?` : `${t('Close advert')} ${a.advertNo}?`}
          onClose={() => setClosing(null)} onSubmit={() => close.mutate(undefined)} busy={close.isPending} action={closing === 'discard' ? t('Discard') : t('Confirm')}>
          {closing === 'close' && a.status === 'PUBLISHED' && <p>{t('The advert is taken off the careers page and no more applications are accepted. Applications already received are kept.')}</p>}
          <AreaField label={t('Reason')} required={closing === 'close'} maxLength={2000} value={reason} onChange={(e) => setReason(e.target.value)} />
        </FormDialog>
      )}
    </Page>
  );
}

// ---- applications -----------------------------------------------------------------------------------------------------

function Applications({ a }: { a: Advert }) {
  const { t } = useI18n();
  const can = useCan();
  const [filter, setFilter] = useState<ApplicationStatus | ''>('');
  const [open, setOpen] = useState<number | null>(null);
  const [text, setText] = useState('');
  const list = useQuery({ queryKey: ['advert-applications', a.id], queryFn: () => api.get<JobApplication[]>(`/recruitment/adverts/${a.id}/applications`) });
  const all = list.data ?? [];
  const q = text.trim().toLowerCase();
  const rows = all.filter((x) => (!filter || x.status === filter) && (!q || x.fullName.toLowerCase().includes(q) || x.nic.toLowerCase().includes(q) || x.applicationNo.toLowerCase().includes(q)));
  const counts = all.reduce<Record<string, number>>((m, x) => ({ ...m, [x.status]: (m[x.status] ?? 0) + 1 }), {});
  const selected = all.find((x) => x.id === open);
  return (
    <section className="card">
      <div className="flex flex-wrap items-center gap-3 border-b border-rule px-5 py-3">
        <h2 className="text-lg font-bold">{t('Applications')} ({all.length})</h2>
        <div className="ml-auto flex flex-wrap items-center gap-2">
          <input className="input !w-56 !py-1.5" placeholder={t('Search name, NIC or number')} aria-label={t('Search applications')} value={text} onChange={(e) => setText(e.target.value)} />
          <select className="input !w-auto !py-1.5" aria-label={t('Status')} value={filter} onChange={(e) => setFilter(e.target.value as ApplicationStatus | '')}>
            <option value="">{t('All statuses')}</option>
            {(Object.keys(applicationLabel) as ApplicationStatus[]).map((s) => <option key={s} value={s}>{t(applicationLabel[s])} ({counts[s] ?? 0})</option>)}
          </select>
          {can('EXPORT') && all.length > 0 && <a className="link inline-flex items-center gap-1" href={`/api/recruitment/adverts/${a.id}/applications.csv`}><Download className="size-4" /> CSV</a>}
        </div>
      </div>
      <div className="overflow-x-auto">
        {list.isPending ? <Loading /> : list.isError ? <Empty>{list.error.message}</Empty> : rows.length === 0 ? (
          <Empty>{all.length === 0 ? t('No applications have been received yet.') : t('No application matches.')}</Empty>
        ) : (
          <table className="w-full">
            <thead><tr>
              <th className="th">{t('Application no.')}</th><th className="th">{t('Name')}</th><th className="th">NIC</th><th className="th">{t('Received')}</th>
              <th className="th">CV</th><th className="th">{t('Status')}</th>
            </tr></thead>
            <tbody>
              {rows.map((x) => (
                <tr key={x.id} className="cursor-pointer hover:bg-canvas" onClick={() => setOpen(x.id)}>
                  <td className="td whitespace-nowrap"><button className="link" onClick={(e) => { e.stopPropagation(); setOpen(x.id); }}>{x.applicationNo}</button></td>
                  <td className="td">{x.fullName}</td>
                  <td className="td whitespace-nowrap">{x.nic}</td>
                  <td className="td whitespace-nowrap">{showTime(x.submittedAt)}</td>
                  <td className="td">{x.cv[0] && <a className="link inline-flex items-center gap-1" onClick={(e) => e.stopPropagation()} href={cvHref(a.id, x)} target="_blank" rel="noreferrer"><FileText className="size-4" /> PDF</a>}</td>
                  <td className="td"><ApplicationBadge status={x.status} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
      {selected && <ApplicationDrawer advertId={a.id} x={selected} onClose={() => setOpen(null)} />}
    </section>
  );
}

const cvHref = (advertId: number, x: JobApplication) => `/api/recruitment/adverts/${advertId}/applications/${x.id}/cv/${x.cv[0].id}`;

const nextSteps: Record<ApplicationStatus, ApplicationStatus[]> = {
  RECEIVED: ['SHORTLISTED', 'NOT_SHORTLISTED'],
  SHORTLISTED: ['SELECTED', 'NOT_SELECTED', 'NOT_SHORTLISTED'],
  NOT_SHORTLISTED: ['SHORTLISTED'],
  SELECTED: ['NOT_SELECTED'],
  NOT_SELECTED: ['SELECTED'],
};
const needsReason = (s: ApplicationStatus) => s === 'NOT_SHORTLISTED' || s === 'NOT_SELECTED';

function ApplicationDrawer({ advertId, x, onClose }: { advertId: number; x: JobApplication; onClose: () => void }) {
  const { t } = useI18n();
  const [next, setNext] = useState<ApplicationStatus | null>(null);
  const [note, setNote] = useState('');
  const save = useSave(() => api.post(`/recruitment/adverts/${advertId}/applications/${x.id}/status`, { status: next, note, version: x.version }),
    'Status recorded.', () => { setNext(null); setNote(''); });
  return (
    <Dialog title={`${x.applicationNo}: ${x.fullName}`} onClose={onClose} side>
      <div className="space-y-5">
        <div className="flex items-center justify-between gap-3"><ApplicationBadge status={x.status} />
          {x.cv[0] && <a className="inline-flex items-center gap-1.5 rounded-md px-3.5 py-1.5 bg-gold font-semibold text-navy-night shadow-sm hover:bg-gold-bar" href={cvHref(advertId, x)} target="_blank" rel="noreferrer"><FileText className="size-4" /> {t('Open CV')}</a>}
        </div>
        {x.statusNote && <p className="rounded-lg bg-canvas px-3 py-2"><b>{x.statusBy}:</b> {x.statusNote}</p>}
        <Facts rows={[
          ['NIC', x.nic], [t('Date of birth'), showDate(x.dateOfBirth)], [t('Gender'), x.gender && t(x.gender.charAt(0) + x.gender.slice(1).toLowerCase())],
          [t('Email'), <a className="link" href={`mailto:${x.email}`}>{x.email}</a>], [t('Telephone'), x.phone], [t('Postal address'), x.address],
          [t('Received'), showTime(x.submittedAt)],
        ]} />
        <div><h3 className="font-semibold text-navy-deep">{t('Qualifications')}</h3><p className="whitespace-pre-line">{x.qualifications}</p></div>
        {x.experience && <div><h3 className="font-semibold text-navy-deep">{t('Work experience')}</h3><p className="whitespace-pre-line">{x.experience}</p></div>}
        <div className="border-t border-rule pt-4">
          <h3 className="mb-2 font-semibold">{t('Record a decision')}</h3>
          <div className="flex flex-wrap gap-2">
            {nextSteps[x.status].map((s) => <Button key={s} look={needsReason(s) ? 'plain' : 'primary'} onClick={() => setNext(s)}>{t(applicationLabel[s])}</Button>)}
          </div>
          <p className="mt-2 text-[12.5px] text-ink-2">{t('Shortlist first; selection decisions follow the examination or interview.')}</p>
        </div>
      </div>
      {next && (
        <FormDialog title={`${t(applicationLabel[next])}: ${x.fullName}`} onClose={() => setNext(null)} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action={t('Confirm')}>
          <AreaField label={needsReason(next) ? t('Reason') : `${t('Note')} (${t('optional')})`} required={needsReason(next)} maxLength={2000}
            hint={needsReason(next) ? t('For example, the requirement the applicant does not meet') : undefined} value={note} onChange={(e) => setNote(e.target.value)} />
        </FormDialog>
      )}
    </Dialog>
  );
}

// ---- preparing ---------------------------------------------------------------------------------------------------------

/** A post can be advertised when it is active and has no permanent holder who is staying. */
const advertisable = (p: Post) => p.status === 'ACTIVE' && !p.holders.some((h) => h.basis === 'PERMANENT' && !h.lastDay);

function Form({ a, onDone }: { a?: Advert; onDone?: () => void }) {
  const { t, nm } = useI18n();
  const navigate = useNavigate();
  const [params] = useSearchParams(); // opened from a vacancy: /recruitment/new?designation=…&grade=…&post=…
  const designations = useRefs('designations').data ?? [], grades = useRefs('grades').data ?? [];
  const snapshot = useSnapshot(today()).data;
  const units = byId(snapshot?.units);
  const schemes = useQuery({ queryKey: ['schemes'], queryFn: () => api.get<Scheme[]>('/recruitment/schemes') }).data;
  const fromVacancy = !a ? params.get('designation') ?? '' : '';
  const [f, setF] = useState({
    title: a?.title ?? (fromVacancy && designations.find((d) => String(d.id) === fromVacancy)?.nameEn) ?? '',
    designationId: String(a?.designationId ?? fromVacancy), gradeId: String(a?.gradeId ?? (fromVacancy ? params.get('grade') ?? '' : '')),
    description: a?.description ?? '', requirements: a?.requirements ?? '', selectionMethod: a?.selectionMethod ?? '', salaryScale: a?.salaryScale ?? '',
    closingDate: a?.closingDate ?? '', sorId: String(a?.sorId ?? ''),
  });
  const [posts, setPosts] = useState<Set<number>>(new Set(a?.posts.map((p) => p.id) ?? (fromVacancy && params.get('post') ? [Number(params.get('post'))] : [])));
  const vacancyTitle = fromVacancy ? designations.find((d) => String(d.id) === fromVacancy)?.nameEn : undefined;
  useEffect(() => { if (vacancyTitle) setF((x) => (x.title ? x : { ...x, title: vacancyTitle })); }, [vacancyTitle]);
  // Schemes that may govern this advert: approved, same designation, and for the same grade or for every grade.
  const usable = (schemes ?? []).filter((x) => (x.status === 'APPROVED' || String(x.id) === f.sorId) && String(x.designationId) === f.designationId
    && (!x.gradeId || !f.gradeId || String(x.gradeId) === f.gradeId));
  const chosenScheme = usable.find((x) => String(x.id) === f.sorId);
  const sorId = f.sorId || (usable.length === 1 && usable[0].status === 'APPROVED' ? String(usable[0].id) : '');
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });
  const choices = (snapshot?.posts ?? []).filter((p) => String(p.designationId) === f.designationId && (advertisable(p) || posts.has(p.id)))
    .sort((x, y) => x.postNo.localeCompare(y.postNo));
  const toggle = (id: number) => setPosts((s) => { const n = new Set(s); if (n.has(id)) n.delete(id); else n.add(id); return n; });
  const chooseDesignation = (e: { target: { value: string } }) => {
    const d = designations.find((x) => String(x.id) === e.target.value);
    setF({ ...f, designationId: e.target.value, title: f.title || (d ? d.nameEn : ''), sorId: '' });
    setPosts(new Set());
  };
  const tomorrow = new Date(Date.parse(today()) + 86_400_000).toISOString().slice(0, 10);
  const save = useSave(() => {
    const body = { ...f, designationId: Number(f.designationId) || null, gradeId: f.gradeId ? Number(f.gradeId) : null, postIds: [...posts],
      sorId: sorId ? Number(sorId) : null };
    return a ? api.put<Advert>('/recruitment/adverts/' + a.id, body) : api.post<Advert>('/recruitment/adverts', body);
  }, 'Advert saved as a draft.', (saved) => (onDone ? onDone() : navigate('/recruitment/' + saved.id, { replace: true })));

  return (
    <Page title={a ? `${t('Edit')} ${a.advertNo}` : t('New job advert')}>
      <form onSubmit={(e) => { e.preventDefault(); save.mutate(undefined); }} className="card max-w-4xl space-y-5 p-5">
        <div className="grid gap-4 sm:grid-cols-2">
          <SelectField label={t('Designation')} required value={f.designationId} onChange={chooseDesignation}>
            <option value="" disabled>{t('Choose a designation')}</option>
            {designations.filter((d) => d.active || String(d.id) === f.designationId).map((d) => <option key={d.id} value={d.id}>{nm(d)}</option>)}
          </SelectField>
          <SelectField label={`${t('Grade')} (${t('optional')})`} value={f.gradeId} onChange={set('gradeId')}>
            <option value="">—</option>
            {grades.filter((d) => d.active || String(d.id) === f.gradeId).map((d) => <option key={d.id} value={d.id}>{nm(d)}</option>)}
          </SelectField>
        </div>
        {f.designationId && (
          <fieldset className="rounded-xl border border-rule p-4">
            <legend className="px-1 font-semibold">{t('Vacant posts to advertise')}</legend>
            {!snapshot ? <Loading /> : choices.length === 0 ? (
              <p className="text-ink-2">{t('This designation has no vacant posts. Posts become vacant when a holder leaves, or are created when a cadre increase is approved.')}</p>
            ) : (
              <ul className="grid gap-1.5 sm:grid-cols-2">
                {choices.map((p) => (
                  <li key={p.id}>
                    <label className="flex cursor-pointer items-center gap-2.5 rounded-lg px-2 py-1.5 hover:bg-canvas">
                      <input type="checkbox" className="size-4" checked={posts.has(p.id)} onChange={() => toggle(p.id)} />
                      <span className="flex-1"><b>{p.postNo}</b> <span className="text-ink-2">{nm(units.get(p.unitId))}</span>
                        {p.holders.some((h) => h.lastDay) && <span className="block text-[12px] text-amber-ink">{t('Holder leaves after')} {showDate(p.holders.find((h) => h.lastDay)!.lastDay)}</span>}
                      </span>
                      <CoverageBadge coverage={p.coverage} />
                    </label>
                  </li>
                ))}
              </ul>
            )}
            <p className="mt-2 text-[12.5px] text-ink-2">{posts.size} {t('selected')}</p>
          </fieldset>
        )}
        {f.designationId && (
          <div className="space-y-2">
            <SelectField label={t('Scheme of recruitment')} required value={sorId} onChange={(e) => setF({ ...f, sorId: e.target.value })}
              hint={t('The advert must follow the approved scheme for this designation.')}>
              <option value="" disabled>{schemes ? (usable.length ? t('Choose the scheme') : t('No approved scheme for this designation')) : t('Loading…')}</option>
              {usable.map((x) => <option key={x.id} value={x.id}>{x.sorNo}: {x.title}{x.grade ? ` (${x.grade})` : ''}</option>)}
            </SelectField>
            {schemes && usable.length === 0 && (
              <p className="rounded-lg bg-amber-tint px-3 py-2 text-amber-ink">
                {t('Record and approve the scheme of recruitment first.')} <Link className="link" to={`/recruitment/schemes?new=1&designation=${f.designationId}${f.gradeId ? `&grade=${f.gradeId}` : ''}`}>{t('Record a scheme')}</Link>
              </p>
            )}
            {(chosenScheme ?? usable.find((x) => String(x.id) === sorId)) && !f.requirements && (
              <Button onClick={() => setF({ ...f, sorId, requirements: (chosenScheme ?? usable.find((x) => String(x.id) === sorId))!.summary })}>{t('Copy the requirements from the scheme')}</Button>
            )}
          </div>
        )}
        <TextField label={t('Title shown to applicants')} required maxLength={200} value={f.title} onChange={set('title')} />
        <AreaField label={t('Duties')} required rows={5} maxLength={20000} value={f.description} onChange={set('description')} />
        <AreaField label={t('Qualifications and experience required')} required rows={5} maxLength={20000} hint={t('As in the approved scheme of recruitment')} value={f.requirements} onChange={set('requirements')} />
        <AreaField label={`${t('Method of selection')} (${t('optional')})`} rows={2} maxLength={5000} value={f.selectionMethod} onChange={set('selectionMethod')} />
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField label={`${t('Salary scale')} (${t('optional')})`} maxLength={200} value={f.salaryScale} onChange={set('salaryScale')} />
          <TextField label={t('Closing date')} type="date" required min={tomorrow} value={f.closingDate} onChange={set('closingDate')} />
        </div>
        <div className="flex justify-end gap-2">
          <Button onClick={() => (onDone ? onDone() : navigate('/recruitment'))}>{t('Cancel')}</Button>
          <Button type="submit" look="primary" disabled={save.isPending}>{t('Save draft')}</Button>
        </div>
      </form>
    </Page>
  );
}
