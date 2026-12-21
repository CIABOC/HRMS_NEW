import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Paperclip, Plus, Trash2 } from 'lucide-react';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  api, type AppraisalView, type Component, type Direction, type Measure, type Objective, type Officer, type ScoreResult,
} from '../../api';
import { showDate, showTime, useSave, words } from '../../lib';
import {
  AreaField, Badge, Button, CheckField, Documents, Empty, Facts, FormDialog, Issues, Loading, Page, SelectField, TextField,
} from '../../ui';
import { AppraisalBadge, measureLabel, n0, n2, num, str, useCriteria, useKpis, useKpiSets } from './shared';

type Ask = { title: string; label: string; required: boolean; action: string; send: (remarks: string) => Promise<unknown>; extra?: 'appeal-outcome' | 'demerit-decision' };

export default function AppraisalPage() {
  const id = Number(useParams().id);
  const a = useQuery({ queryKey: ['perf', 'appraisal', id], queryFn: () => api.get<AppraisalView>(`/performance/appraisals/${id}`) });
  if (a.isPending) return <Loading />;
  if (a.isError) return <Empty>{a.error.message}</Empty>;
  return <Workspace a={a.data} />;
}

function Workspace({ a }: { a: AppraisalView }) {
  const navigate = useNavigate();
  const base = `/performance/appraisals/${a.id}`;
  const can = (x: string) => a.actions.includes(x);
  const [ask, setAsk] = useState<Ask | null>(null);
  const [people, setPeople] = useState(false);
  const simple = (path: string, done: string) => useSave(() => api.post(base + path), done); // eslint-disable-line react-hooks/rules-of-hooks
  const agree = simple('/agree', 'Your agreement is recorded.');
  const submitSelf = simple('/submit-self', 'Sent to the supervisor.');
  const submitReview = simple('/submit-review', 'Sent to the reviewing officer.');
  const upload = useSave(({ file, lineId }: { file: File; lineId?: number }) => {
    const body = new FormData();
    body.append('file', file);
    return api.post(base + '/evidence' + (lineId ? `?lineId=${lineId}` : ''), body);
  }, 'Evidence attached.');
  const remove = useSave((fileId: number) => api.del(`${base}/evidence/${fileId}`), 'Evidence removed.');
  const result = a.frozenResult ?? a.result;
  const remarks = (title: string, label: string, required: boolean, path: string, action: string, extra?: Ask['extra']): Ask =>
    ({ title, label, required, action, extra, send: (r) => api.post(base + path, { remarks: r }) });

  return (
    <Page title={`${a.employeeNo} ${a.employeeName}`} actions={<Link to="/performance" className="link inline-flex items-center gap-1"><ArrowLeft className="size-4" /> All appraisals</Link>}>
      <section className="card grid gap-4 p-4 md:grid-cols-[1fr_auto]">
        <Facts rows={[
          ['Period', `${a.period.name} (${showDate(a.period.startDate)} to ${showDate(a.period.endDate)})`],
          ['Status', <AppraisalBadge key="s" status={a.status} />],
          ['Supervisor', a.supervisor], ['Reviewing officer', a.reviewer],
          ['Your part', a.parts.length ? a.parts.map((p) => (p === 'HR' ? 'HR' : words(p))).join(', ') : 'Viewer'],
          ...(!a.employeeHasAccount ? [['Employee account', 'Not linked to a user; HR acts for the employee.'] as [string, ReactNode]] : []),
        ]} />
        <div className="flex flex-wrap content-start gap-2 md:max-w-sm md:justify-end">
          {can('agree') && <Button look="primary" disabled={a.planProblems.length > 0 || agree.isPending} onClick={() => agree.mutate(undefined)}>Agree the goals</Button>}
          {can('submit-self') && <Button look="primary" onClick={() => submitSelf.mutate(undefined)} disabled={submitSelf.isPending}>Submit self-evaluation</Button>}
          {can('submit-review') && <Button look="primary" onClick={() => submitReview.mutate(undefined)} disabled={submitReview.isPending}>Send for review</Button>}
          {can('return-to-employee') && <Button onClick={() => setAsk(remarks('Return to the employee', 'What needs to change', true, '/return-to-employee', 'Return'))}>Return to employee</Button>}
          {can('approve') && <Button look="primary" onClick={() => setAsk(remarks('Approve the appraisal', 'Reviewing officer’s comments', false, '/approve', 'Approve'))}>Approve</Button>}
          {can('return-to-supervisor') && <Button onClick={() => setAsk(remarks('Return to the supervisor', 'What needs to change', true, '/return-to-supervisor', 'Return'))}>Return to supervisor</Button>}
          {can('acknowledge') && <Button look="primary" onClick={() => setAsk(remarks('Acknowledge the result', 'Your comments (optional)', false, '/acknowledge', 'Acknowledge'))}>Acknowledge</Button>}
          {can('appeal') && <Button look="danger" onClick={() => setAsk(remarks('Appeal against the result', 'Grounds of appeal', true, '/appeal', 'Appeal'))}>Appeal</Button>}
          {can('decide-appeal') && <Button look="primary" onClick={() => setAsk({ ...remarks('Decide the appeal', 'Decision and reasons', true, '', 'Record decision'), extra: 'appeal-outcome', send: () => Promise.resolve() })}>Decide appeal</Button>}
          {can('people') && <Button onClick={() => setPeople(true)}>Change supervisor / reviewer</Button>}
          {can('delete') && <Button look="danger" onClick={() => setAsk({ ...remarks('Delete the appraisal', 'Reason', true, '/delete', 'Delete'), send: async (r) => { await api.post(base + '/delete', { remarks: r }); navigate('/performance'); } })}>Delete</Button>}
        </div>
      </section>

      {a.status === 'PLANNING' && <Agreement a={a} />}
      {can('plan') ? <Planner a={a} /> : <Goals a={a} onUpload={(file, lineId) => upload.mutate({ file, lineId })} onRemove={(f) => remove.mutate(f)} />}
      {a.status !== 'PLANNING' && <Score title={a.frozenResult ? 'Approved result' : 'Calculated result (verified figures)'} r={result} self={a.selfResult} />}
      <Demerits a={a} setAsk={setAsk} />
      <section className="card space-y-3 p-4">
        <h2 className="text-lg font-bold">Evidence for the appraisal as a whole</h2>
        <Documents list={a.evidence} base={base + '/evidence'} busy={upload.isPending}
          onUpload={can('evidence') ? (file) => upload.mutate({ file }) : undefined} onRemove={can('evidence') ? (f) => remove.mutate(f) : undefined} />
      </section>
      <Comments a={a} />
      {a.increment && <section className="card p-4"><h2 className="mb-2 text-lg font-bold">Salary increment</h2><Facts rows={[
        ['Decision', words(a.increment.decision)], ['Prepared by', a.increment.preparedBy], ['Decided by', a.increment.decidedBy ?? '–'],
      ]} /></section>}
      <History a={a} />
      {ask && <AskDialog ask={ask} a={a} onClose={() => setAsk(null)} />}
      {people && <PeopleDialog a={a} onClose={() => setPeople(false)} />}
    </Page>
  );
}

function Agreement({ a }: { a: AppraisalView }) {
  return (
    <section className="card space-y-2 p-4">
      <h2 className="text-lg font-bold">Agreement of goals</h2>
      <p>The employee and the supervisor each agree the responsibilities, targets and weights. Changing them withdraws both agreements.</p>
      <div className="flex gap-2"><Badge tone={a.employeeAgreed ? 'green' : 'grey'}>Employee {a.employeeAgreed ? 'agreed' : 'has not agreed'}</Badge>
        <Badge tone={a.supervisorAgreed ? 'green' : 'grey'}>Supervisor {a.supervisorAgreed ? 'agreed' : 'has not agreed'}</Badge></div>
      <Issues list={a.planProblems} />
    </section>
  );
}

// ---- planning ---------------------------------------------------------------------------------------------------------

type Draft = { id: number | null; kpiId: number | null; objectiveId: number | null; title: string; measure: Measure; direction: Direction; unitLabel: string; target: string; weight: string; cap: string };
type RatingDraft = { id: number | null; criterionId: number | null; weight: string };

function Planner({ a }: { a: AppraisalView }) {
  const kpis = useKpis();
  const criteria = useCriteria();
  const sets = useKpiSets();
  const objectives = useQuery({ queryKey: ['perf', 'objectives', a.period.id], queryFn: () => api.get<Objective[]>(`/performance/periods/${a.period.id}/objectives`) });
  const fromServer = () => a.lines.map((l): Draft => ({
    id: l.id, kpiId: l.kpiId, objectiveId: l.objectiveId, title: l.title, measure: l.measure, direction: l.direction, unitLabel: l.unitLabel ?? '',
    target: str(l.target), weight: str(l.weight), cap: str(l.cap),
  }));
  const [lines, setLines] = useState<Draft[]>(fromServer);
  const [ratings, setRatings] = useState<RatingDraft[]>(() => a.ratings.map((r) => ({ id: r.id, criterionId: r.criterionId, weight: str(r.weight) })));
  const [setId, setSetId] = useState('');
  useEffect(() => {
    setLines(fromServer());
    setRatings(a.ratings.map((r) => ({ id: r.id, criterionId: r.criterionId, weight: str(r.weight) })));
  }, [a.version]); // eslint-disable-line react-hooks/exhaustive-deps
  const save = useSave(() => api.put(`/performance/appraisals/${a.id}/plan`, {
    lines: lines.map((l) => ({ ...l, unitLabel: l.unitLabel || null, target: num(l.target), weight: num(l.weight), cap: num(l.cap) })),
    ratings: ratings.map((r) => ({ id: r.id, criterionId: r.criterionId, weight: num(r.weight) })),
  }), 'Goals saved.');
  const apply = useSave(() => api.post(`/performance/appraisals/${a.id}/apply-set`, { kpiSetId: Number(setId) }), 'Goals taken from the KPI set.', () => setSetId(''));
  const set = (i: number, patch: Partial<Draft>) => setLines(lines.map((l, j) => (j === i ? { ...l, ...patch } : l)));
  const total = lines.reduce((s, l) => s + (Number(l.weight) || 0), 0);
  const pickKpi = (i: number, kpiId: number | null) => {
    const k = kpis.data?.find((x) => x.id === kpiId);
    set(i, k ? { kpiId: k.id, title: k.name, measure: k.measure, direction: k.direction, unitLabel: k.unitLabel ?? '', target: str(k.defaultTarget) || lines[i].target, cap: str(k.cap) } : { kpiId: null });
  };
  const ratingTotal = (c: Component) => ratings.filter((r) => criteria.data?.find((x) => x.id === r.criterionId)?.component === c).reduce((s, r) => s + (Number(r.weight) || 0), 0);

  return (
    <section className="card space-y-4 p-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <h2 className="text-lg font-bold">Responsibilities, targets and weights</h2>
        <div className="flex items-end gap-2">
          <SelectField label="Replace with a KPI set" value={setId} onChange={(e) => setSetId(e.target.value)}>
            <option value="">Choose…</option>
            {(sets.data ?? []).filter((s) => s.active).map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
          </SelectField>
          <Button disabled={!setId || apply.isPending} onClick={() => apply.mutate(undefined)}>Apply</Button>
        </div>
      </div>
      <div className="overflow-x-auto">
        <table className="w-full min-w-[1000px]">
          <thead><tr><th className="th">KPI</th><th className="th">Responsibility</th><th className="th">Objective</th><th className="th">Measure</th><th className="th">Better when</th>
            <th className="th">Unit</th><th className="th num">Target</th><th className="th num">Weight %</th><th className="th num">Cap</th><th className="th" /></tr></thead>
          <tbody>{lines.map((l, i) => (
            <tr key={i}>
              <td className="td"><select aria-label="KPI" className="input" value={l.kpiId ?? ''} onChange={(e) => pickKpi(i, e.target.value ? Number(e.target.value) : null)}>
                <option value="">Own</option>{(kpis.data ?? []).filter((k) => k.active || k.id === l.kpiId).map((k) => <option key={k.id} value={k.id}>{k.code}</option>)}</select></td>
              <td className="td"><input aria-label="Responsibility" className="input" value={l.title} onChange={(e) => set(i, { title: e.target.value })} /></td>
              <td className="td"><select aria-label="Objective" className="input" value={l.objectiveId ?? ''} onChange={(e) => set(i, { objectiveId: e.target.value ? Number(e.target.value) : null })}>
                <option value="">–</option>{(objectives.data ?? []).map((o) => <option key={o.id} value={o.id}>{o.title}</option>)}</select></td>
              <td className="td"><select aria-label="Measure" className="input" value={l.measure} onChange={(e) => set(i, { measure: e.target.value as Measure })}>
                {Object.entries(measureLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></td>
              <td className="td"><select aria-label="Better when" className="input" value={l.direction} onChange={(e) => set(i, { direction: e.target.value as Direction })}>
                <option value="HIGHER">Higher</option><option value="LOWER">Lower</option></select></td>
              <td className="td"><input aria-label="Unit" className="input w-24" value={l.unitLabel} onChange={(e) => set(i, { unitLabel: e.target.value })} /></td>
              <td className="td"><input aria-label="Target" type="number" step="any" min="0" className="input w-24 text-right" value={l.target} onChange={(e) => set(i, { target: e.target.value })} /></td>
              <td className="td"><input aria-label="Weight" type="number" step="any" min="0" max="100" className="input w-20 text-right" value={l.weight} onChange={(e) => set(i, { weight: e.target.value })} /></td>
              <td className="td"><input aria-label="Cap" type="number" step="any" min="100" max="200" placeholder="100" className="input w-20 text-right" value={l.cap} onChange={(e) => set(i, { cap: e.target.value })} /></td>
              <td className="td"><button aria-label="Remove" onClick={() => setLines(lines.filter((_, j) => j !== i))} className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button></td>
            </tr>
          ))}</tbody>
          <tfoot><tr><td className="td" colSpan={7}><Button look="quiet" onClick={() => setLines([...lines, { id: null, kpiId: null, objectiveId: null, title: '', measure: 'NUMBER', direction: 'HIGHER', unitLabel: '', target: '', weight: '', cap: '' }])}><Plus className="size-4" /> Add a responsibility</Button></td>
            <td className={`td num font-bold ${Math.abs(total - 100) > 0.001 ? 'text-red-ink' : 'text-green-ink'}`}>{n0(total)}</td><td className="td" colSpan={2} /></tr></tfoot>
        </table>
      </div>
      <div>
        <h3 className="mb-2 font-semibold">Behaviour and development criteria</h3>
        <table className="w-full max-w-2xl">
          <thead><tr><th className="th">Criterion</th><th className="th">Component</th><th className="th num">Weight % within component</th><th className="th" /></tr></thead>
          <tbody>{ratings.map((r, i) => {
            const c = criteria.data?.find((x) => x.id === r.criterionId);
            return (
              <tr key={i}>
                <td className="td"><select aria-label="Criterion" className="input" value={r.criterionId ?? ''} onChange={(e) => setRatings(ratings.map((x, j) => (j === i ? { ...x, criterionId: Number(e.target.value) || null } : x)))}>
                  <option value="">Choose…</option>{(criteria.data ?? []).filter((x) => x.active || x.id === r.criterionId).map((x) => <option key={x.id} value={x.id}>{x.name}</option>)}</select></td>
                <td className="td">{c ? words(c.component) : '–'}</td>
                <td className="td"><input aria-label="Weight" type="number" step="any" className="input w-24 text-right" value={r.weight} onChange={(e) => setRatings(ratings.map((x, j) => (j === i ? { ...x, weight: e.target.value } : x)))} /></td>
                <td className="td"><button aria-label="Remove" onClick={() => setRatings(ratings.filter((_, j) => j !== i))} className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button></td>
              </tr>
            );
          })}</tbody>
        </table>
        <div className="mt-2 flex flex-wrap items-center gap-3">
          <Button look="quiet" onClick={() => setRatings([...ratings, { id: null, criterionId: null, weight: '' }])}><Plus className="size-4" /> Add a criterion</Button>
          <span className="text-ink-2">Behaviour total {n0(ratingTotal('BEHAVIOUR'))}, development total {n0(ratingTotal('DEVELOPMENT'))}: each used component must total 100.</span>
        </div>
      </div>
      <div className="flex justify-end"><Button look="primary" disabled={save.isPending} onClick={() => save.mutate(undefined)}>Save goals</Button></div>
    </section>
  );
}

// ---- achievements -----------------------------------------------------------------------------------------------------

function Goals({ a, onUpload, onRemove }: { a: AppraisalView; onUpload: (f: File, lineId: number) => void; onRemove: (fileId: number) => void }) {
  const self = a.actions.includes('self');
  const evaluate = a.actions.includes('evaluate');
  const evidence = a.actions.includes('evidence');
  const scores = new Map(a.result.lines.map((l) => [l.id, l]));
  const init = () => Object.fromEntries(a.lines.map((l) => [l.id, {
    selfActual: str(l.selfActual), selfNote: l.selfNote ?? '', actual: str(l.actual ?? l.selfActual), supervisorNote: l.supervisorNote ?? '',
    excluded: l.excludedReason !== null, excludedReason: l.excludedReason ?? '',
  }]));
  const [v, setV] = useState(init);
  const [rv, setRv] = useState(() => Object.fromEntries(a.ratings.map((r) => [r.id, { selfScore: str(r.selfScore), score: str(r.score ?? r.selfScore), note: r.note ?? '' }])));
  const [comment, setComment] = useState((self ? a.employeeComment : a.supervisorComment) ?? '');
  useEffect(() => {
    setV(init());
    setRv(Object.fromEntries(a.ratings.map((r) => [r.id, { selfScore: str(r.selfScore), score: str(r.score ?? r.selfScore), note: r.note ?? '' }])));
  }, [a.version]); // eslint-disable-line react-hooks/exhaustive-deps
  const saveSelf = useSave(() => api.put(`/performance/appraisals/${a.id}/self`, {
    lines: a.lines.map((l) => ({ id: l.id, selfActual: num(v[l.id].selfActual), selfNote: v[l.id].selfNote })),
    ratings: a.ratings.map((r) => ({ id: r.id, selfScore: num(rv[r.id].selfScore) })), comment,
  }), 'Self-evaluation saved.');
  const saveEval = useSave(() => api.put(`/performance/appraisals/${a.id}/evaluation`, {
    lines: a.lines.map((l) => ({ id: l.id, actual: num(v[l.id].actual), supervisorNote: v[l.id].supervisorNote, excludedReason: v[l.id].excluded ? v[l.id].excludedReason : null })),
    ratings: a.ratings.map((r) => ({ id: r.id, score: num(rv[r.id].score), note: rv[r.id].note })), comment,
  }), 'Evaluation saved.');
  const set = (id: number, patch: Partial<(typeof v)[number]>) => setV({ ...v, [id]: { ...v[id], ...patch } });
  const scale = a.policy.ratingScale;

  return (
    <section className="card space-y-4 p-4">
      <h2 className="text-lg font-bold">Responsibilities and achievements</h2>
      <div className="overflow-x-auto">
        <table className="w-full min-w-[900px]">
          <thead><tr><th className="th">Responsibility</th><th className="th num">Target</th><th className="th num">Self-assessed</th><th className="th num">Verified</th>
            <th className="th num">Score</th><th className="th num">Weight</th><th className="th num">Points</th><th className="th">Evidence</th></tr></thead>
          <tbody>{a.lines.map((l) => {
            const s = scores.get(l.id);
            return (
              <tr key={l.id} className="align-top">
                <td className="td"><p className="font-semibold">{l.title}</p>
                  <p className="text-[12.5px] text-ink-2">{measureLabel[l.measure]}, {l.direction === 'HIGHER' ? 'higher' : 'lower'} is better{l.unitLabel ? `, in ${l.unitLabel}` : ''}</p>
                  {self ? <input aria-label="Your note" placeholder="Your note" className="input mt-1" value={v[l.id].selfNote} onChange={(e) => set(l.id, { selfNote: e.target.value })} />
                    : l.selfNote && <p className="mt-1 text-[12.5px]">Employee: {l.selfNote}</p>}
                  {evaluate ? <>
                    <input aria-label="Supervisor note" placeholder="Supervisor note" className="input mt-1" value={v[l.id].supervisorNote} onChange={(e) => set(l.id, { supervisorNote: e.target.value })} />
                    <CheckField label="Approved exception: exclude from the score" checked={v[l.id].excluded} onChange={(e) => set(l.id, { excluded: e.target.checked })} />
                    {v[l.id].excluded && <input aria-label="Reason for exclusion" placeholder="Reason, e.g. approved long leave" required className="input mt-1" value={v[l.id].excludedReason} onChange={(e) => set(l.id, { excludedReason: e.target.value })} />}
                  </> : <>
                    {l.supervisorNote && <p className="mt-1 text-[12.5px]">Supervisor: {l.supervisorNote}</p>}
                    {l.excludedReason && <p className="mt-1"><Badge tone="amber">Excluded: {l.excludedReason}</Badge></p>}
                  </>}
                </td>
                <td className="td num">{n0(l.target)}</td>
                <td className="td num">{self ? <input aria-label="Self-assessed achievement" type="number" min="0" step="any" className="input w-24 text-right" value={v[l.id].selfActual} onChange={(e) => set(l.id, { selfActual: e.target.value })} /> : n0(l.selfActual)}</td>
                <td className="td num">{evaluate ? <input aria-label="Verified achievement" type="number" min="0" step="any" className="input w-24 text-right" value={v[l.id].actual} onChange={(e) => set(l.id, { actual: e.target.value })} /> : n0(l.actual)}</td>
                <td className="td num">{n2(s?.score)}</td>
                <td className="td num">{n0(l.weight)}%{s && !s.excluded && Math.abs(s.effectiveWeight - l.weight) > 0.001 && <span className="block text-[12px] text-ink-2">counts {n2(s.effectiveWeight)}%</span>}</td>
                <td className="td num font-semibold">{n2(s?.points)}</td>
                <td className="td"><LineEvidence list={a.lineEvidence[l.id] ?? []} base={`/performance/appraisals/${a.id}/evidence`} canAdd={evidence}
                  onUpload={(f) => onUpload(f, l.id)} onRemove={onRemove} /></td>
              </tr>
            );
          })}</tbody>
        </table>
      </div>
      {a.ratings.length > 0 && (
        <table className="w-full max-w-3xl">
          <thead><tr><th className="th">Criterion</th><th className="th">Component</th><th className="th num">Weight</th><th className="th num">Self-rating</th><th className="th num">Supervisor rating</th></tr></thead>
          <tbody>{a.ratings.map((r) => (
            <tr key={r.id} className="align-top">
              <td className="td">{r.name}{evaluate ? <input aria-label="Note" placeholder="Note" className="input mt-1" value={rv[r.id].note} onChange={(e) => setRv({ ...rv, [r.id]: { ...rv[r.id], note: e.target.value } })} /> : r.note && <p className="text-[12.5px] text-ink-2">{r.note}</p>}</td>
              <td className="td">{words(r.component)}</td><td className="td num">{n0(r.weight)}%</td>
              <td className="td num">{self ? <RatingInput scale={scale} value={rv[r.id].selfScore} onChange={(x) => setRv({ ...rv, [r.id]: { ...rv[r.id], selfScore: x } })} /> : n0(r.selfScore)}</td>
              <td className="td num">{evaluate ? <RatingInput scale={scale} value={rv[r.id].score} onChange={(x) => setRv({ ...rv, [r.id]: { ...rv[r.id], score: x } })} /> : n0(r.score)}</td>
            </tr>
          ))}</tbody>
        </table>
      )}
      {(self || evaluate) && <>
        <AreaField label={self ? 'Your comments' : 'Supervisor’s comments'} value={comment} maxLength={4000} onChange={(e) => setComment(e.target.value)} />
        <div className="flex justify-end">
          {self && <Button look="primary" disabled={saveSelf.isPending} onClick={() => saveSelf.mutate(undefined)}>Save self-evaluation</Button>}
          {evaluate && <Button look="primary" disabled={saveEval.isPending} onClick={() => saveEval.mutate(undefined)}>Save evaluation</Button>}
        </div>
      </>}
    </section>
  );
}

function RatingInput({ scale, value, onChange }: { scale: { label: string; score: number }[]; value: string; onChange: (v: string) => void }) {
  return (
    <select aria-label="Rating" className="input !w-auto" value={value} onChange={(e) => onChange(e.target.value)}>
      <option value="">–</option>
      {!scale.some((s) => String(s.score) === value) && value && <option value={value}>{value}</option>}
      {scale.map((s) => <option key={s.label} value={s.score}>{s.label} ({s.score})</option>)}
    </select>
  );
}

function LineEvidence({ list, base, canAdd, onUpload, onRemove }: { list: { id: number; fileName: string; uploadedBy: string }[]; base: string; canAdd: boolean; onUpload: (f: File) => void; onRemove: (id: number) => void }) {
  const input = useRef<HTMLInputElement>(null);
  return (
    <div className="space-y-1">
      {list.map((f) => (
        <div key={f.id} className="flex items-center gap-1"><a className="link truncate text-[12.5px]" href={`/api${base}/${f.id}`}>{f.fileName}</a>
          {canAdd && <button aria-label={`Remove ${f.fileName}`} onClick={() => onRemove(f.id)} className="rounded p-0.5 text-red-ink hover:bg-red-tint"><Trash2 className="size-3.5" /></button>}</div>
      ))}
      {canAdd && <>
        <input ref={input} type="file" accept=".pdf,.png,.jpg,.jpeg" className="hidden" aria-label="Choose evidence" onChange={(e) => { const f = e.target.files?.[0]; if (f) onUpload(f); e.target.value = ''; }} />
        <Button look="quiet" className="!px-1 !py-0" onClick={() => input.current?.click()}><Paperclip className="size-3.5" /> Add</Button>
      </>}
    </div>
  );
}

// ---- results ----------------------------------------------------------------------------------------------------------

function Score({ title, r, self }: { title: string; r: ScoreResult; self: ScoreResult }) {
  return (
    <section className="card space-y-3 p-4">
      <h2 className="text-lg font-bold">{title}</h2>
      <div className="grid gap-4 lg:grid-cols-[1fr_auto]">
        <table className="w-full">
          <thead><tr><th className="th">Component</th><th className="th num">Policy weight</th><th className="th num">Counts</th><th className="th num">Score</th><th className="th num">Contribution</th></tr></thead>
          <tbody>
            {r.components.map((c) => <tr key={c.name}><td className="td">{c.name}</td><td className="td num">{n0(c.policyWeight)}%</td><td className="td num">{n2(c.effectiveWeight)}%</td><td className="td num">{n2(c.score)}</td><td className="td num">{n2(c.contribution)}</td></tr>)}
            <tr className="font-semibold"><td className="td" colSpan={4}>Gross performance (GEPI)</td><td className="td num">{n2(r.gepi)}</td></tr>
            <tr><td className="td" colSpan={4}>Approved demerits {n2(r.demeritsApproved)}, capped at {n0(r.demeritCap)} (DMI)</td><td className="td num">−{n2(r.dmi)}</td></tr>
            <tr className="text-lg font-bold"><td className="td" colSpan={4}>Net performance (NEPI)</td><td className="td num">{n2(r.nepi)}</td></tr>
          </tbody>
        </table>
        <div className="min-w-56 space-y-2 rounded-xl bg-navy-tint p-4 text-center">
          <p className="text-ink-2">NEPI</p>
          <p className="text-4xl font-extrabold text-navy-deep tabular-nums">{n2(r.nepi)}</p>
          {r.category && <p className="font-bold">{r.category}</p>}
          {r.recommendation && <p className="text-[12.5px] text-ink-2">{r.recommendation}</p>}
          <p className="border-t border-rule pt-2 text-[12.5px] text-ink-2">Employee’s own estimate: {n2(self.nepi)}</p>
        </div>
      </div>
      {!r.complete && <Issues list={r.missing.map((m) => 'Missing: ' + m)} />}
      <p className="text-[12.5px] text-ink-2">The system calculates; the reviewing officer approves. Missing evidence is not counted as zero, and approved exceptions are excluded with their weight shared among the rest.</p>
    </section>
  );
}

function Demerits({ a, setAsk }: { a: AppraisalView; setAsk: (x: Ask) => void }) {
  const [open, setOpen] = useState(false);
  const base = `/performance/appraisals/${a.id}/demerits`;
  if (a.demerits.length === 0 && !a.actions.includes('propose-demerit')) return null;
  return (
    <section className="card space-y-3 p-4">
      <div className="flex items-center justify-between"><h2 className="text-lg font-bold">Demerits</h2>
        {a.actions.includes('propose-demerit') && <Button onClick={() => setOpen(true)}><Plus className="size-4" /> Propose a demerit</Button>}</div>
      <p className="text-[12.5px] text-ink-2">Only established, attributable breaches of approved procedures. The employee may respond before the reviewing officer decides. A breach already penalised elsewhere must not be counted again.</p>
      {a.demerits.length === 0 ? <p className="text-ink-2">None.</p> : (
        <table className="w-full"><thead><tr><th className="th">Date</th><th className="th">Breach</th><th className="th">Severity</th><th className="th num">Points</th><th className="th">Status</th><th className="th" /></tr></thead>
          <tbody>{a.demerits.map((d) => (
            <tr key={d.id} className="align-top">
              <td className="td whitespace-nowrap">{showDate(d.eventDate)}</td>
              <td className="td"><p>{d.description}</p><p className="text-[12.5px] text-ink-2">Proposed by {d.proposedBy}</p>
                {d.employeeResponse && <p className="mt-1 text-[12.5px]">Employee’s response: {d.employeeResponse}</p>}
                {d.decisionNote && <p className="mt-1 text-[12.5px]">Decision by {d.decidedBy}: {d.decisionNote}</p>}</td>
              <td className="td">{a.policy.severities.find((s) => s.code === d.severity)?.name ?? d.severity}</td>
              <td className="td num">{n2(d.points)}</td>
              <td className="td"><Badge tone={d.status === 'APPROVED' ? 'red' : d.status === 'OVERTURNED' ? 'grey' : 'amber'}>{words(d.status)}</Badge></td>
              <td className="td space-x-1 text-right whitespace-nowrap">
                {d.status === 'PROPOSED' && a.actions.includes('respond-demerit') && <Button look="quiet" onClick={() => setAsk({ title: 'Respond to the demerit', label: 'Your response', required: true, action: 'Send', send: (r) => api.post(`${base}/${d.id}/response`, { remarks: r }) })}>Respond</Button>}
                {d.status === 'PROPOSED' && a.actions.includes('decide-demerit') && <Button look="quiet" onClick={() => setAsk({ title: 'Decide the demerit', label: 'Reasons', required: true, action: 'Record decision', extra: 'demerit-decision', send: (r) => api.post(`${base}/${d.id}/decision`, { approve: r.startsWith('1'), remarks: r.slice(1) }) })}>Decide</Button>}
              </td>
            </tr>
          ))}</tbody></table>
      )}
      {open && <DemeritDialog a={a} onClose={() => setOpen(false)} />}
    </section>
  );
}

function DemeritDialog({ a, onClose }: { a: AppraisalView; onClose: () => void }) {
  const [f, setF] = useState({ eventDate: '', description: '', severity: '' });
  const save = useSave(() => api.post(`/performance/appraisals/${a.id}/demerits`, f), 'Demerit proposed. The employee can respond before it is decided.', onClose);
  return (
    <FormDialog title="Propose a demerit" onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action="Propose">
      <TextField label="Date of the event" type="date" required min={a.period.startDate} max={a.period.endDate} value={f.eventDate} onChange={(e) => setF({ ...f, eventDate: e.target.value })} />
      <AreaField label="The established breach and the evidence for it" required maxLength={4000} value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} />
      <SelectField label="Severity" required value={f.severity} onChange={(e) => setF({ ...f, severity: e.target.value })}>
        <option value="">Choose…</option>{a.policy.severities.map((s) => <option key={s.code} value={s.code}>{s.name} ({n0(s.points)} points)</option>)}
      </SelectField>
    </FormDialog>
  );
}

function Comments({ a }: { a: AppraisalView }) {
  const rows: [string, ReactNode][] = [];
  if (a.employeeComment) rows.push(['Employee', a.employeeComment]);
  if (a.supervisorComment) rows.push(['Supervisor', a.supervisorComment]);
  if (a.reviewerComment) rows.push(['Reviewing officer', a.reviewerComment]);
  if (a.approvedBy) rows.push(['Approved', `${a.approvedBy}, ${showTime(a.approvedAt)}`]);
  if (a.acknowledgedAt) rows.push(['Acknowledged', showTime(a.acknowledgedAt)]);
  if (a.appealReason) rows.push(['Appeal', a.appealReason]);
  if (a.appealOutcome) rows.push(['Appeal decision', `${words(a.appealOutcome)} by ${a.appealDecidedBy}: ${a.appealDecision}`]);
  if (rows.length === 0) return null;
  return <section className="card p-4"><h2 className="mb-2 text-lg font-bold">Comments and decisions</h2><Facts rows={rows} /></section>;
}

function History({ a }: { a: AppraisalView }) {
  return (
    <details className="card p-4">
      <summary className="cursor-pointer text-lg font-bold">History ({a.history.length})</summary>
      <ol className="mt-3 space-y-1.5">{a.history.map((e) => (
        <li key={e.id} className="grid grid-cols-[140px_1fr] gap-3"><span className="text-ink-2 tabular-nums">{showTime(e.occurredAt)}</span>
          <span><b>{e.username}</b> {words(e.action)}{e.remarks ? `: ${e.remarks}` : ''}</span></li>
      ))}</ol>
    </details>
  );
}

// ---- dialogs ----------------------------------------------------------------------------------------------------------

function AskDialog({ ask, a, onClose }: { ask: Ask; a: AppraisalView; onClose: () => void }) {
  const [text, setText] = useState('');
  const [choice, setChoice] = useState('');
  const save = useSave(() => {
    if (ask.extra === 'appeal-outcome') return api.post(`/performance/appraisals/${a.id}/appeal-decision`, { outcome: choice, remarks: text });
    if (ask.extra === 'demerit-decision') return ask.send((choice === 'APPROVE' ? '1' : '0') + text);
    return ask.send(text);
  }, 'Done.', onClose);
  return (
    <FormDialog title={ask.title} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending || (!!ask.extra && !choice)} action={ask.action}>
      {ask.extra === 'appeal-outcome' && <SelectField label="Outcome" required value={choice} onChange={(e) => setChoice(e.target.value)}>
        <option value="">Choose…</option><option value="UPHELD">Upheld: the result stands and becomes final</option><option value="REVISED">Revised: back to the supervisor to re-evaluate</option>
      </SelectField>}
      {ask.extra === 'demerit-decision' && <SelectField label="Decision" required value={choice} onChange={(e) => setChoice(e.target.value)}>
        <option value="">Choose…</option><option value="APPROVE">Approve: deduct the points</option><option value="OVERTURN">Overturn: no deduction</option>
      </SelectField>}
      <AreaField label={ask.label} required={ask.required} maxLength={4000} value={text} onChange={(e) => setText(e.target.value)} />
    </FormDialog>
  );
}

function PeopleDialog({ a, onClose }: { a: AppraisalView; onClose: () => void }) {
  const officers = useQuery({ queryKey: ['perf', 'officers'], queryFn: () => api.get<Officer[]>('/performance/officers') });
  const [f, setF] = useState({ supervisor: a.supervisor, reviewer: a.reviewer, reason: '' });
  const save = useSave(() => api.put(`/performance/appraisals/${a.id}/people`, f), 'Saved.', onClose);
  const list = (officers.data ?? []).filter((o) => o.employeeId !== a.employeeId);
  return (
    <FormDialog title="Change supervisor or reviewing officer" onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <SelectField label="Supervisor" required value={f.supervisor} onChange={(e) => setF({ ...f, supervisor: e.target.value })}>
        {list.map((o) => <option key={o.username} value={o.username}>{o.displayName} ({o.username})</option>)}</SelectField>
      <SelectField label="Reviewing officer" required value={f.reviewer} onChange={(e) => setF({ ...f, reviewer: e.target.value })}>
        {list.map((o) => <option key={o.username} value={o.username}>{o.displayName} ({o.username})</option>)}</SelectField>
      <AreaField label="Reason" required value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} />
    </FormDialog>
  );
}
