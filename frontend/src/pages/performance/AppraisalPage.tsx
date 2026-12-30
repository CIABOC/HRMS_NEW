import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { ArrowLeft, Check, ChevronDown, Paperclip, Plus, Trash2 } from 'lucide-react';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  api, type AppraisalStatus, type AppraisalView, type Component, type Direction, type Line, type Measure, type Objective, type Officer,
  type PolicyConfig, type ScoreResult,
} from '../../api';
import { showDate, showTime, useSave, words } from '../../lib';
import {
  AreaField, Badge, Button, CheckField, Documents, Empty, Facts, FormDialog, Issues, Loading, Page, SelectField, TextField,
} from '../../ui';
import { AppraisalBadge, measureLabel, n0, n2, num, str, useCriteria, useKpis, useKpiSets } from './shared';

type Ask = { title: string; label: string; required: boolean; action: string; send: (remarks: string) => Promise<unknown>; extra?: 'appeal-outcome' | 'demerit-decision' };

/** Saves what is on screen; registered by the form that holds the figures, so "Submit" never sends stale figures. */
type Saver = { current: (() => Promise<unknown>) | null };

export default function AppraisalPage() {
  const id = Number(useParams().id);
  const a = useQuery({ queryKey: ['perf', 'appraisal', id], queryFn: () => api.get<AppraisalView>(`/performance/appraisals/${id}`) });
  if (a.isPending) return <Loading />;
  if (a.isError) return <Empty>{a.error.message}</Empty>;
  return <Workspace a={a.data} />;
}

function useDebounced<T>(value: T, ms = 350) {
  const [v, setV] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setV(value), ms);
    return () => clearTimeout(t);
  }, [value, ms]);
  return v;
}

function Workspace({ a }: { a: AppraisalView }) {
  const navigate = useNavigate();
  const base = `/performance/appraisals/${a.id}`;
  const can = (x: string) => a.actions.includes(x);
  const [ask, setAsk] = useState<Ask | null>(null);
  const [people, setPeople] = useState(false);
  const [planDirty, setPlanDirty] = useState(false);
  const [draft, setDraft] = useState<string | null>(null);
  const saver = useRef<() => Promise<unknown>>(null) as Saver;

  // The figures being typed are previewed with the server's own calculation; nothing is saved until "Save".
  const editing = can('self') || can('evaluate');
  const verified = can('evaluate');
  const pending = useDebounced(draft);
  const preview = useQuery({
    queryKey: ['perf', 'preview', a.id, a.version, pending],
    queryFn: () => api.post<ScoreResult>(base + '/preview', JSON.parse(pending!)),
    enabled: editing && pending !== null, placeholderData: keepPreviousData, retry: false, staleTime: Infinity,
  });
  const saved = editing ? (verified ? a.result : a.selfResult) : null;
  const shown = panelResult(a, editing ? (preview.data ?? saved!) : null);

  const saveFirst = async () => { if (saver.current) await saver.current(); };
  const agree = useSave(() => api.post(base + '/agree'), 'Your agreement is recorded.');
  const submitSelf = useSave(async () => { await saveFirst(); return api.post(base + '/submit-self'); }, 'Sent to your supervisor.');
  const submitReview = useSave(async () => { await saveFirst(); return api.post(base + '/submit-review'); }, 'Sent to the reviewing officer.');
  const upload = useSave(({ file, lineId }: { file: File; lineId?: number }) => {
    const body = new FormData();
    body.append('file', file);
    return api.post(base + '/evidence' + (lineId ? `?lineId=${lineId}` : ''), body);
  }, 'Evidence attached.');
  const remove = useSave((fileId: number) => api.del(`${base}/evidence/${fileId}`), 'Evidence removed.');
  const remarks = (title: string, label: string, required: boolean, path: string, action: string, extra?: Ask['extra']): Ask =>
    ({ title, label, required, action, extra, send: (r) => api.post(base + path, { remarks: r }) });

  const missing = editing ? (preview.data ?? saved!).missing : [];
  const pendingDemerits = a.demerits.filter((d) => d.status === 'PROPOSED').length;
  const blockers = [
    ...(can('agree') ? a.planProblems : []),
    ...(can('agree') && planDirty ? ['Save the goals before agreeing them.'] : []),
    ...(can('submit-self') || can('submit-review') ? missing.map((m) => 'Still to fill in: ' + m.replace(/^Actual achievement of /, 'the achievement for ').replace(/^Rating of /, 'the rating for ')) : []),
    ...(can('approve') && pendingDemerits ? [`Decide the ${pendingDemerits === 1 ? 'proposed demerit' : `${pendingDemerits} proposed demerits`} below before approving.`] : []),
  ];

  const primary: ReactNode[] = [];
  const secondary: ReactNode[] = [];
  if (can('agree')) primary.push(<Button key="agree" look="primary" disabled={a.planProblems.length > 0 || planDirty || agree.isPending} onClick={() => agree.mutate(undefined)}><Check className="size-4" /> Agree the goals</Button>);
  if (can('submit-self')) primary.push(<Button key="ss" look="primary" disabled={missing.length > 0 || submitSelf.isPending} onClick={() => submitSelf.mutate(undefined)}>Save and submit to supervisor</Button>);
  if (can('submit-review')) primary.push(<Button key="sr" look="primary" disabled={missing.length > 0 || submitReview.isPending} onClick={() => submitReview.mutate(undefined)}>Save and send for review</Button>);
  if (can('approve')) primary.push(<Button key="ap" look="primary" disabled={pendingDemerits > 0} onClick={() => setAsk(remarks('Approve the appraisal', 'Reviewing officer’s comments', false, '/approve', 'Approve'))}>Approve the result</Button>);
  if (can('acknowledge')) primary.push(<Button key="ack" look="primary" onClick={() => setAsk(remarks('Acknowledge the result', 'Your comments (optional)', false, '/acknowledge', 'Acknowledge'))}>Acknowledge</Button>);
  if (can('decide-appeal')) primary.push(<Button key="da" look="primary" onClick={() => setAsk({ ...remarks('Decide the appeal', 'Decision and reasons', true, '', 'Record decision'), extra: 'appeal-outcome', send: () => Promise.resolve() })}>Decide the appeal</Button>);
  if (can('return-to-employee')) secondary.push(<Button key="re" onClick={() => setAsk(remarks('Return to the employee', 'What needs to change', true, '/return-to-employee', 'Return'))}>Return to employee</Button>);
  if (can('return-to-supervisor')) secondary.push(<Button key="rs" onClick={() => setAsk(remarks('Return to the supervisor', 'What needs to change', true, '/return-to-supervisor', 'Return'))}>Return to supervisor</Button>);
  if (can('appeal')) secondary.push(<Button key="appeal" look="danger" onClick={() => setAsk(remarks('Appeal against the result', 'Grounds of appeal', true, '/appeal', 'Appeal'))}>Appeal</Button>);
  if (can('people')) secondary.push(<Button key="people" look="quiet" onClick={() => setPeople(true)}>Change supervisor or reviewer</Button>);
  if (can('delete')) secondary.push(<Button key="del" look="quiet" className="!text-red-ink" onClick={() => setAsk({ ...remarks('Delete the appraisal', 'Reason', true, '/delete', 'Delete'), send: async (r) => { await api.post(base + '/delete', { remarks: r }); navigate('/performance'); } })}>Delete</Button>);

  const g = guidance(a);
  const planning = a.status === 'PLANNING';

  return (
    <Page title={`${a.employeeNo} ${a.employeeName}`} actions={<Link to="/performance" className="link inline-flex items-center gap-1"><ArrowLeft className="size-4" /> All appraisals</Link>}>
      <section className="card space-y-4 p-4">
        <div className="flex flex-wrap items-center gap-x-6 gap-y-1 text-ink-2">
          <span><b className="text-ink">{a.period.name}</b> ({showDate(a.period.startDate)} to {showDate(a.period.endDate)})</span>
          <span>Supervisor <b className="text-ink">{a.supervisor}</b></span>
          <span>Reviewing officer <b className="text-ink">{a.reviewer}</b></span>
          <span>You: <b className="text-ink">{a.parts.length ? a.parts.map((p) => (p === 'HR' ? 'HR' : words(p))).join(', ') : 'viewer'}</b></span>
          <AppraisalBadge status={a.status} />
        </div>
        <Stepper status={a.status} />
      </section>

      <section className={`card border-l-4 p-4 ${primary.length ? 'border-l-gold' : 'border-l-line'}`} aria-live="polite">
        <p className="text-[12.5px] font-semibold tracking-wide text-ink-2 uppercase">{primary.length ? 'Your next step' : 'Where this stands'}</p>
        <h2 className="mt-0.5 text-lg font-bold">{g.title}</h2>
        <p className="mt-1 max-w-3xl">{g.text}</p>
        {!a.employeeHasAccount && <p className="mt-1 text-[12.5px] text-ink-2">The employee has no user account, so HR acts for them.</p>}
        {blockers.length > 0 && <div className="mt-3"><Issues list={blockers} /></div>}
        {(primary.length > 0 || secondary.length > 0) && (
          <div className="mt-3 flex flex-wrap items-center gap-2">{primary}{secondary.length > 0 && primary.length > 0 && <span className="mx-1 h-6 w-px bg-rule" />}{secondary}</div>
        )}
      </section>

      <div className={planning ? 'space-y-4' : 'grid items-start gap-4 lg:grid-cols-[minmax(0,1fr)_340px]'}>
        <div className="min-w-0 space-y-4">
          {planning && <Agreement a={a} />}
          {can('plan') ? <Planner a={a} onDirty={setPlanDirty} />
            : planning ? <PlanView a={a} />
              : <Achievements a={a} result={shown.result} saver={saver} onDraft={setDraft}
                onUpload={(file, lineId) => upload.mutate({ file, lineId })} onRemove={(f) => remove.mutate(f)} />}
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
        </div>
        {!planning && (
          <aside className="order-first space-y-4 lg:order-none lg:sticky lg:top-20">
            <ScorePanel title={shown.title} note={shown.note} r={shown.result} policy={a.policy} live={editing} busy={preview.isFetching}
              estimate={a.status !== 'IN_PROGRESS' && !can('self') ? a.selfResult : null} />
          </aside>
        )}
      </div>
      {ask && <AskDialog ask={ask} a={a} onClose={() => setAsk(null)} />}
      {people && <PeopleDialog a={a} onClose={() => setPeople(false)} />}
    </Page>
  );
}

/** Which result the side panel shows, and how it is described. */
function panelResult(a: AppraisalView, live: ScoreResult | null): { result: ScoreResult; title: string; note: string } {
  if (live) {
    return a.actions.includes('self')
      ? { result: live, title: 'Your estimate', note: 'Worked out from your own figures as you type. Your supervisor verifies them; only the verified figures count.' }
      : { result: live, title: 'Result from your figures', note: 'Worked out from the verified figures as you type. Saved when you press Save.' };
  }
  if (a.frozenResult) return { result: a.frozenResult, title: 'Approved result', note: 'Frozen at approval with the rules version it used.' };
  if (a.status === 'IN_PROGRESS') return { result: a.selfResult, title: 'Employee’s estimate', note: 'From the employee’s own figures so far. The supervisor verifies them next.' };
  return { result: a.result, title: 'Calculated result', note: 'From the verified figures. The reviewing officer approves it.' };
}

// ---- progress and guidance ---------------------------------------------------------------------------------------------

const STEPS: { status: AppraisalStatus; label: string; who: string }[] = [
  { status: 'PLANNING', label: 'Agree goals', who: 'Employee and supervisor' },
  { status: 'IN_PROGRESS', label: 'Self-assessment', who: 'Employee' },
  { status: 'SUPERVISOR_REVIEW', label: 'Verification', who: 'Supervisor' },
  { status: 'REVIEW', label: 'Review and approval', who: 'Reviewing officer' },
  { status: 'APPROVED', label: 'Acknowledgement', who: 'Employee' },
  { status: 'FINAL', label: 'Final', who: 'Used for increments' },
];

function Stepper({ status }: { status: AppraisalStatus }) {
  const at = status === 'APPEALED' ? 4 : STEPS.findIndex((s) => s.status === status);
  return (
    <ol className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6" aria-label="Progress of the appraisal">
      {STEPS.map((s, i) => {
        const done = i < at || status === 'FINAL';
        const now = i === at && status !== 'FINAL';
        return (
          <li key={s.status} aria-current={now ? 'step' : undefined} className="flex items-start gap-2">
            <span className={`mt-0.5 grid size-6 shrink-0 place-items-center rounded-full text-[12px] font-bold ${done ? 'bg-navy-deep text-white' : now ? 'bg-gold text-navy-night ring-4 ring-gold-soft' : 'bg-[#eceff4] text-ink-2'}`}>
              {done ? <Check className="size-3.5" /> : i + 1}
            </span>
            <span className="min-w-0 leading-tight">
              <span className={`block font-semibold ${now ? 'text-navy-deep' : done ? 'text-ink' : 'text-ink-2'}`}>{s.label}</span>
              <span className="block text-[12px] text-ink-2">{now && status === 'APPEALED' ? <span className="font-semibold text-red-ink">Under appeal</span> : s.who}</span>
            </span>
          </li>
        );
      })}
    </ol>
  );
}

function guidance(a: AppraisalView): { title: string; text: string } {
  const can = (x: string) => a.actions.includes(x);
  switch (a.status) {
    case 'PLANNING': {
      const waiting = [!a.employeeAgreed && 'the employee', !a.supervisorAgreed && 'the supervisor'].filter(Boolean).join(' and ');
      if (can('agree')) return { title: 'Check and agree the goals', text: 'Check each responsibility, its target and its weight below. The weights must add up to 100. When they are right, agree them. The appraisal starts once both the employee and the supervisor have agreed. Changing the goals afterwards cancels both agreements.' };
      return { title: 'Goals are being agreed', text: `Waiting for ${waiting} to agree the goals.${can('plan') ? ' You can still change them.' : ''}` };
    }
    case 'IN_PROGRESS':
      if (can('self')) return { title: 'Record what you achieved', text: 'For each responsibility, enter what you actually achieved during the period and attach evidence. Then rate yourself on each criterion. These are your own figures: your supervisor checks them. Submit when everything is filled in. Your work is kept if you save and come back later.' };
      return { title: 'Self-assessment', text: `Waiting for the employee to record their achievements and submit them.${can('propose-demerit') ? ' As supervisor you can attach evidence or propose a demerit meanwhile.' : ''}` };
    case 'SUPERVISOR_REVIEW':
      if (can('evaluate')) return { title: 'Check the achievements', text: 'Check each figure against the evidence and enter the figure you have verified. The employee’s figure is filled in as a starting point. Rate each criterion. Exclude a responsibility only for an approved exception such as long leave or a transfer, and give the reason. Then send the appraisal to the reviewing officer.' };
      return { title: 'Verification', text: `Waiting for the supervisor (${a.supervisor}) to check the achievements.` };
    case 'REVIEW':
      if (can('approve')) return { title: 'Review and approve', text: 'Check the verified figures and the calculation beside them. Decide every proposed demerit first. Then approve, or return the appraisal to the supervisor saying what needs to change. Approval freezes the result together with the rules version it used.' };
      return { title: 'Review and approval', text: `Waiting for the reviewing officer (${a.reviewer}) to review and approve.` };
    case 'APPROVED':
      if (can('acknowledge')) return { title: 'Read and acknowledge your result', text: 'Your appraisal is approved. Read the result and how it was worked out. Acknowledge it to make it final. If you disagree, appeal and give your grounds; someone who took no part in the appraisal decides.' };
      return { title: 'Acknowledgement', text: 'Approved. Waiting for the employee to acknowledge the result or appeal.' };
    case 'APPEALED':
      if (can('decide-appeal')) return { title: 'Decide the appeal', text: 'Read the grounds of appeal and the evidence. Uphold the result to make it final, or revise it, which sends the appraisal back to the supervisor.' };
      return { title: 'Under appeal', text: 'Waiting for an authority who took no part in the appraisal to decide the appeal.' };
    case 'FINAL':
      return { title: 'Complete', text: 'This appraisal is final. Its result counts towards salary increments and the Career Performance Index.' };
  }
}

function Agreement({ a }: { a: AppraisalView }) {
  return (
    <section className="card flex flex-wrap items-center gap-3 p-4">
      <h2 className="mr-2 font-bold">Agreement</h2>
      <Badge tone={a.employeeAgreed ? 'green' : 'grey'}>{a.employeeAgreed ? '✓ Employee agreed' : 'Employee has not agreed'}</Badge>
      <Badge tone={a.supervisorAgreed ? 'green' : 'grey'}>{a.supervisorAgreed ? '✓ Supervisor agreed' : 'Supervisor has not agreed'}</Badge>
    </section>
  );
}

// ---- planning ---------------------------------------------------------------------------------------------------------

type Draft = { id: number | null; kpiId: number | null; objectiveId: number | null; title: string; measure: Measure; direction: Direction; unitLabel: string; target: string; weight: string; cap: string };
type RatingDraft = { id: number | null; criterionId: number | null; weight: string };

function WeightMeter({ total, label }: { total: number; label: string }) {
  const ok = Math.abs(total - 100) < 0.001;
  return (
    <div className="flex min-w-56 items-center gap-2" aria-label={`${label}: ${n0(total)} of 100`}>
      <span className="text-ink-2">{label}</span>
      <span className="h-2 flex-1 overflow-hidden rounded-full bg-[#eceff4]"><span className={`block h-full rounded-full ${ok ? 'bg-green-ink' : total > 100 ? 'bg-red-ink' : 'bg-gold'}`} style={{ width: `${Math.min(100, total)}%` }} /></span>
      <span className={`font-bold tabular-nums ${ok ? 'text-green-ink' : 'text-red-ink'}`}>{n0(total)} / 100</span>
    </div>
  );
}

function Planner({ a, onDirty }: { a: AppraisalView; onDirty: (dirty: boolean) => void }) {
  const kpis = useKpis();
  const criteria = useCriteria();
  const sets = useKpiSets();
  const objectives = useQuery({ queryKey: ['perf', 'objectives', a.period.id], queryFn: () => api.get<Objective[]>(`/performance/periods/${a.period.id}/objectives`) });
  const fromServer = () => a.lines.map((l): Draft => ({
    id: l.id, kpiId: l.kpiId, objectiveId: l.objectiveId, title: l.title, measure: l.measure, direction: l.direction, unitLabel: l.unitLabel ?? '',
    target: str(l.target), weight: str(l.weight), cap: str(l.cap),
  }));
  const ratingsFromServer = () => a.ratings.map((r): RatingDraft => ({ id: r.id, criterionId: r.criterionId, weight: str(r.weight) }));
  const [lines, setLines] = useState<Draft[]>(fromServer);
  const [ratings, setRatings] = useState<RatingDraft[]>(ratingsFromServer);
  const [setId, setSetId] = useState('');
  const [more, setMore] = useState(() => a.lines.some((l) => l.cap !== null || l.objectiveId !== null));
  useEffect(() => {
    setLines(fromServer());
    setRatings(ratingsFromServer());
  }, [a.version]); // eslint-disable-line react-hooks/exhaustive-deps
  const dirty = JSON.stringify(lines) !== JSON.stringify(fromServer()) || JSON.stringify(ratings) !== JSON.stringify(ratingsFromServer());
  useEffect(() => onDirty(dirty), [dirty, onDirty]);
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
  const used = (c: Component) => ratings.some((r) => criteria.data?.find((x) => x.id === r.criterionId)?.component === c);

  return (
    <section className="card space-y-4 p-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 className="text-lg font-bold">Responsibilities, targets and weights</h2>
          <p className="max-w-3xl text-ink-2">Each responsibility is scored by comparing what is achieved with its target: achieved ÷ target × 100 when more is better,
            target ÷ achieved × 100 when less is better (for example days taken), up to {n0(a.policy.scoreCap)}. The weight says how much it counts.</p>
        </div>
        {(sets.data ?? []).some((s) => s.active) ? (
          <div className="flex items-end gap-2">
            <SelectField label={a.lines.length ? 'Replace with a KPI set' : 'Start from a KPI set'} value={setId} onChange={(e) => setSetId(e.target.value)}>
              <option value="">Choose…</option>
              {(sets.data ?? []).filter((s) => s.active).map((s) => <option key={s.id} value={s.id}>{s.name}{s.jobFamily ? ` (${s.jobFamily})` : ''}</option>)}
            </SelectField>
            <Button disabled={!setId || apply.isPending} onClick={() => apply.mutate(undefined)}>Apply</Button>
          </div>
        ) : null}
      </div>
      <div className="overflow-x-auto">
        <table className="w-full min-w-[860px]">
          <thead><tr><th className="th">From the KPI library</th><th className="th">Responsibility</th>{more && <th className="th">Objective</th>}<th className="th">Measured as</th><th className="th">Better when</th>
            <th className="th">Unit</th><th className="th num">Target</th><th className="th num">Weight %</th>{more && <th className="th num">Score cap</th>}<th className="th" /></tr></thead>
          <tbody>{lines.map((l, i) => (
            <tr key={i}>
              <td className="td"><select aria-label="KPI" className="input" value={l.kpiId ?? ''} onChange={(e) => pickKpi(i, e.target.value ? Number(e.target.value) : null)}>
                <option value="">Own wording</option>{(kpis.data ?? []).filter((k) => k.active || k.id === l.kpiId).map((k) => <option key={k.id} value={k.id}>{k.code}: {k.name}</option>)}</select></td>
              <td className="td"><input aria-label="Responsibility" className="input min-w-48" value={l.title} onChange={(e) => set(i, { title: e.target.value })} /></td>
              {more && <td className="td"><select aria-label="Objective" className="input" value={l.objectiveId ?? ''} onChange={(e) => set(i, { objectiveId: e.target.value ? Number(e.target.value) : null })}>
                <option value="">–</option>{(objectives.data ?? []).map((o) => <option key={o.id} value={o.id}>{o.title}</option>)}</select></td>}
              <td className="td"><select aria-label="Measured as" className="input" value={l.measure} onChange={(e) => set(i, { measure: e.target.value as Measure })}>
                {Object.entries(measureLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</select></td>
              <td className="td"><select aria-label="Better when" className="input" value={l.direction} onChange={(e) => set(i, { direction: e.target.value as Direction })}>
                <option value="HIGHER">More is better</option><option value="LOWER">Less is better</option></select></td>
              <td className="td"><input aria-label="Unit" placeholder="e.g. files" className="input w-24" value={l.unitLabel} onChange={(e) => set(i, { unitLabel: e.target.value })} /></td>
              <td className="td"><input aria-label="Target" type="number" step="any" min="0" className="input w-24 text-right" value={l.target} onChange={(e) => set(i, { target: e.target.value })} /></td>
              <td className="td"><input aria-label="Weight" type="number" step="any" min="0" max="100" className="input w-20 text-right" value={l.weight} onChange={(e) => set(i, { weight: e.target.value })} /></td>
              {more && <td className="td"><input aria-label="Score cap" type="number" step="any" min="100" max="200" placeholder={n0(a.policy.scoreCap)} className="input w-20 text-right" value={l.cap} onChange={(e) => set(i, { cap: e.target.value })} /></td>}
              <td className="td"><button aria-label={`Remove ${l.title || 'responsibility'}`} onClick={() => setLines(lines.filter((_, j) => j !== i))} className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button></td>
            </tr>
          ))}</tbody>
        </table>
      </div>
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap gap-2">
          <Button look="quiet" onClick={() => setLines([...lines, { id: null, kpiId: null, objectiveId: null, title: '', measure: 'NUMBER', direction: 'HIGHER', unitLabel: '', target: '', weight: '', cap: '' }])}><Plus className="size-4" /> Add a responsibility</Button>
          <Button look="quiet" onClick={() => setMore(!more)}>{more ? 'Fewer columns' : 'Objective and score cap'}</Button>
        </div>
        <WeightMeter total={total} label="Weights" />
      </div>
      <div className="border-t border-rule pt-4">
        <h3 className="font-semibold">Behaviour and development</h3>
        <p className="mb-2 text-ink-2">Rated on the scale of the rules ({a.policy.ratingScale.map((s) => s.label).join(', ')}). They count for {n0(a.policy.behaviourWeight)}% and {n0(a.policy.developmentWeight)}% of the result.</p>
        <table className="w-full max-w-2xl">
          <thead><tr><th className="th">Criterion</th><th className="th">Part</th><th className="th num">Weight % within the part</th><th className="th" /></tr></thead>
          <tbody>{ratings.map((r, i) => {
            const c = criteria.data?.find((x) => x.id === r.criterionId);
            return (
              <tr key={i}>
                <td className="td"><select aria-label="Criterion" className="input" value={r.criterionId ?? ''} onChange={(e) => setRatings(ratings.map((x, j) => (j === i ? { ...x, criterionId: Number(e.target.value) || null } : x)))}>
                  <option value="">Choose…</option>{(criteria.data ?? []).filter((x) => x.active || x.id === r.criterionId).map((x) => <option key={x.id} value={x.id}>{x.name}</option>)}</select></td>
                <td className="td">{c ? words(c.component) : '–'}</td>
                <td className="td"><input aria-label="Weight" type="number" step="any" className="input w-24 text-right" value={r.weight} onChange={(e) => setRatings(ratings.map((x, j) => (j === i ? { ...x, weight: e.target.value } : x)))} /></td>
                <td className="td"><button aria-label="Remove criterion" onClick={() => setRatings(ratings.filter((_, j) => j !== i))} className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button></td>
              </tr>
            );
          })}</tbody>
        </table>
        <div className="mt-2 flex flex-wrap items-center gap-x-6 gap-y-2">
          <Button look="quiet" onClick={() => setRatings([...ratings, { id: null, criterionId: null, weight: '' }])}><Plus className="size-4" /> Add a criterion</Button>
          {used('BEHAVIOUR') && <WeightMeter total={ratingTotal('BEHAVIOUR')} label="Behaviour" />}
          {used('DEVELOPMENT') && <WeightMeter total={ratingTotal('DEVELOPMENT')} label="Development" />}
        </div>
      </div>
      <div className="flex items-center justify-end gap-3 border-t border-rule pt-4">
        {dirty && <Badge tone="amber">Unsaved changes</Badge>}
        <Button look="primary" disabled={save.isPending || !dirty} onClick={() => save.mutate(undefined)}>Save goals</Button>
      </div>
    </section>
  );
}

/** The goals, read-only, for someone who takes part but cannot change them. */
function PlanView({ a }: { a: AppraisalView }) {
  return (
    <section className="card space-y-3 p-4">
      <h2 className="text-lg font-bold">Responsibilities, targets and weights</h2>
      <table className="w-full"><thead><tr><th className="th">Responsibility</th><th className="th">Better when</th><th className="th num">Target</th><th className="th num">Weight</th></tr></thead>
        <tbody>{a.lines.map((l) => <tr key={l.id}><td className="td">{l.title}</td><td className="td">{l.direction === 'HIGHER' ? 'More' : 'Less'}</td><td className="td num">{n0(l.target)} {l.unitLabel}</td><td className="td num">{n0(l.weight)}%</td></tr>)}</tbody></table>
    </section>
  );
}

// ---- achievements -----------------------------------------------------------------------------------------------------

type LineDraft = { selfActual: string; selfNote: string; actual: string; supervisorNote: string; excluded: boolean; excludedReason: string };
type RatingValues = { selfScore: string; score: string; note: string };

function Achievements({ a, result, saver, onDraft, onUpload, onRemove }: {
  a: AppraisalView; result: ScoreResult; saver: Saver; onDraft: (body: string | null) => void;
  onUpload: (f: File, lineId: number) => void; onRemove: (fileId: number) => void;
}) {
  const self = a.actions.includes('self');
  const evaluate = a.actions.includes('evaluate');
  const evidence = a.actions.includes('evidence');
  const showVerified = evaluate || a.lines.some((l) => l.actual !== null || l.excludedReason !== null);
  const init = () => Object.fromEntries(a.lines.map((l): [number, LineDraft] => [l.id, {
    selfActual: str(l.selfActual), selfNote: l.selfNote ?? '', actual: str(l.actual ?? l.selfActual), supervisorNote: l.supervisorNote ?? '',
    excluded: l.excludedReason !== null, excludedReason: l.excludedReason ?? '',
  }]));
  const initRatings = () => Object.fromEntries(a.ratings.map((r): [number, RatingValues] => [r.id, { selfScore: str(r.selfScore), score: str(r.score ?? r.selfScore), note: r.note ?? '' }]));
  const initComment = () => (self ? a.employeeComment : a.supervisorComment) ?? '';
  const [v, setV] = useState(init);
  const [rv, setRv] = useState(initRatings);
  const [comment, setComment] = useState(initComment);
  useEffect(() => {
    setV(init());
    setRv(initRatings());
    setComment(initComment());
  }, [a.version]); // eslint-disable-line react-hooks/exhaustive-deps

  const selfBody = () => ({
    lines: a.lines.map((l) => ({ id: l.id, selfActual: num(v[l.id].selfActual), selfNote: v[l.id].selfNote })),
    ratings: a.ratings.map((r) => ({ id: r.id, selfScore: num(rv[r.id].selfScore) })), comment,
  });
  const evalBody = () => ({
    lines: a.lines.map((l) => ({ id: l.id, actual: num(v[l.id].actual), supervisorNote: v[l.id].supervisorNote, excludedReason: v[l.id].excluded ? v[l.id].excludedReason : null })),
    ratings: a.ratings.map((r) => ({ id: r.id, score: num(rv[r.id].score), note: rv[r.id].note })), comment,
  });
  const dirty = JSON.stringify([v, rv, comment]) !== JSON.stringify([init(), initRatings(), initComment()]);
  const saveSelf = useSave(() => api.put(`/performance/appraisals/${a.id}/self`, selfBody()), 'Saved. You can come back and finish later.');
  const saveEval = useSave(() => api.put(`/performance/appraisals/${a.id}/evaluation`, evalBody()), 'Evaluation saved.');

  // The form tells the page what to preview and how to save before a submission.
  const previewBody = self || evaluate ? JSON.stringify({
    verified: evaluate,
    lines: a.lines.map((l) => ({ id: l.id, actual: num(self ? v[l.id].selfActual : v[l.id].actual), excluded: evaluate && v[l.id].excluded })),
    ratings: a.ratings.map((r) => ({ id: r.id, score: num(self ? rv[r.id].selfScore : rv[r.id].score) })),
  }) : null;
  useEffect(() => onDraft(previewBody), [previewBody, onDraft]);
  useEffect(() => {
    saver.current = self ? () => api.put(`/performance/appraisals/${a.id}/self`, selfBody())
      : evaluate ? () => api.put(`/performance/appraisals/${a.id}/evaluation`, evalBody()) : null;
    return () => { saver.current = null; };
  });

  const set = (id: number, patch: Partial<LineDraft>) => setV({ ...v, [id]: { ...v[id], ...patch } });
  const scores = new Map(result.lines.map((l) => [l.id, l]));
  const cap = (l: Line) => l.cap ?? a.policy.scoreCap;
  const filled = a.lines.filter((l) => (self ? v[l.id].selfActual : evaluate ? v[l.id].actual : str(l.actual ?? l.selfActual)) !== '').length;

  return (
    <section className="card space-y-4 p-4">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="text-lg font-bold">Responsibilities and achievements</h2>
        <span className="text-ink-2">{filled} of {a.lines.length} filled in</span>
      </div>
      <ol className="space-y-3">
        {a.lines.map((l, i) => {
          const s = scores.get(l.id);
          const d = v[l.id];
          const excluded = evaluate ? d.excluded : l.excludedReason !== null;
          // The arithmetic is shown from the same result as the score, so the two always agree.
          const figure = s?.actual ?? null;
          return (
            <li key={l.id} className={`rounded-lg border p-3 ${excluded ? 'border-dashed border-line bg-canvas' : 'border-rule'}`}>
              <div className="grid gap-3 md:grid-cols-[minmax(0,1fr)_220px]">
                <div className="min-w-0 space-y-2">
                  <div>
                    <p className="font-semibold"><span className="mr-1.5 text-ink-2">{i + 1}.</span>{l.title}</p>
                    <p className="text-[12.5px] text-ink-2">Target <b className="text-ink">{n0(l.target)}{l.unitLabel ? ` ${l.unitLabel}` : ''}</b> · {l.direction === 'HIGHER' ? 'more is better' : 'less is better'} · weight {n0(l.weight)}% · {measureLabel[l.measure].toLowerCase()}</p>
                  </div>
                  <div className="flex flex-wrap gap-3">
                    <FigureBox label={self ? 'What you achieved' : 'Employee’s figure'} unit={l.unitLabel} editable={self} value={self ? d.selfActual : str(l.selfActual)}
                      onChange={(x) => set(l.id, { selfActual: x })} />
                    {showVerified && <FigureBox label="Verified figure" unit={l.unitLabel} editable={evaluate && !d.excluded} value={evaluate ? d.actual : str(l.actual)}
                      onChange={(x) => set(l.id, { actual: x })} strong />}
                  </div>
                  {self ? <input aria-label={`Your note on ${l.title}`} placeholder="Note for your supervisor (optional)" className="input" value={d.selfNote} onChange={(e) => set(l.id, { selfNote: e.target.value })} />
                    : l.selfNote && <p className="text-[12.5px]"><span className="text-ink-2">Employee:</span> {l.selfNote}</p>}
                  {evaluate ? <>
                    <input aria-label={`Supervisor note on ${l.title}`} placeholder="Your note (optional)" className="input" value={d.supervisorNote} onChange={(e) => set(l.id, { supervisorNote: e.target.value })} />
                    <CheckField label="Approved exception: leave this responsibility out of the score" checked={d.excluded} onChange={(e) => set(l.id, { excluded: e.target.checked })} />
                    {d.excluded && <input aria-label="Reason for leaving it out" placeholder="Reason, e.g. approved medical leave from June to August" required className="input" value={d.excludedReason} onChange={(e) => set(l.id, { excludedReason: e.target.value })} />}
                  </> : <>
                    {l.supervisorNote && <p className="text-[12.5px]"><span className="text-ink-2">Supervisor:</span> {l.supervisorNote}</p>}
                    {l.excludedReason && <Badge tone="amber">Left out: {l.excludedReason}</Badge>}
                  </>}
                  <LineEvidence list={a.lineEvidence[l.id] ?? []} base={`/performance/appraisals/${a.id}/evidence`} canAdd={evidence}
                    onUpload={(f) => onUpload(f, l.id)} onRemove={onRemove} />
                </div>
                <LineScoreBox line={l} cap={cap(l)} actual={figure} score={s?.score ?? null} points={s?.points ?? null} effectiveWeight={s?.effectiveWeight ?? l.weight} excluded={excluded} />
              </div>
            </li>
          );
        })}
      </ol>

      {a.ratings.length > 0 && (
        <div className="space-y-2 border-t border-rule pt-4">
          <h3 className="font-semibold">Behaviour and development</h3>
          {a.ratings.map((r) => (
            <div key={r.id} className="space-y-2 rounded-lg border border-rule p-3">
              <div className="min-w-0">
                <p className="font-semibold">{r.name}</p>
                <p className="text-[12.5px] text-ink-2">{words(r.component)} · weight {n0(r.weight)}% of the part{!self && r.selfScore !== null ? ` · employee rated ${label(a.policy, r.selfScore)}` : ''}</p>
                {evaluate ? <input aria-label={`Note on ${r.name}`} placeholder="Note (optional)" className="input mt-1" value={rv[r.id].note} onChange={(e) => setRv({ ...rv, [r.id]: { ...rv[r.id], note: e.target.value } })} />
                  : r.note && <p className="mt-1 text-[12.5px]">{r.note}</p>}
              </div>
              <div>
                {self ? <RatingPicker scale={a.policy.ratingScale} name={r.name} value={rv[r.id].selfScore} onChange={(x) => setRv({ ...rv, [r.id]: { ...rv[r.id], selfScore: x } })} />
                  : evaluate ? <RatingPicker scale={a.policy.ratingScale} name={r.name} value={rv[r.id].score} onChange={(x) => setRv({ ...rv, [r.id]: { ...rv[r.id], score: x } })} />
                    : <Badge tone={r.score === null ? 'grey' : 'blue'}>{r.score === null ? 'Not rated yet' : label(a.policy, r.score)}</Badge>}
              </div>
            </div>
          ))}
        </div>
      )}
      {(self || evaluate) && <div className="space-y-3 border-t border-rule pt-4">
        <AreaField label={self ? 'Your comments on the year' : 'Your comments as supervisor'} value={comment} maxLength={4000} onChange={(e) => setComment(e.target.value)} />
        <div className="flex items-center justify-end gap-3">
          {dirty && <Badge tone="amber">Unsaved changes</Badge>}
          {self && <Button disabled={saveSelf.isPending || !dirty} onClick={() => saveSelf.mutate(undefined)}>Save and finish later</Button>}
          {evaluate && <Button disabled={saveEval.isPending || !dirty} onClick={() => saveEval.mutate(undefined)}>Save</Button>}
        </div>
      </div>}
    </section>
  );
}

const label = (policy: PolicyConfig, score: number) => {
  const s = policy.ratingScale.find((x) => x.score === score);
  return s ? `${s.label} (${n0(score)})` : n0(score);
};

function FigureBox({ label: text, unit, editable, value, onChange, strong }: { label: string; unit: string | null; editable: boolean; value: string; onChange: (v: string) => void; strong?: boolean }) {
  return (
    <label className="block">
      <span className="mb-1 block text-[12.5px] font-semibold text-ink-2">{text}</span>
      {editable
        ? <span className="flex items-center gap-1.5"><input type="number" min="0" step="any" inputMode="decimal" className="input w-32 text-right text-base font-semibold" value={value} onChange={(e) => onChange(e.target.value)} />{unit && <span className="text-ink-2">{unit}</span>}</span>
        : <span className={`block py-1.5 tabular-nums ${strong ? 'text-base font-bold' : ''}`}>{value === '' ? '–' : `${n0(Number(value))}${unit ? ` ${unit}` : ''}`}</span>}
    </label>
  );
}

/** The score of one responsibility with its arithmetic, as in the worked examples of the concept note. */
function LineScoreBox({ line, cap, actual, score, points, effectiveWeight, excluded }: {
  line: Line; cap: number; actual: number | null; score: number | null; points: number | null; effectiveWeight: number; excluded: boolean;
}) {
  if (excluded) return <div className="rounded-md bg-white p-3 text-[12.5px] text-ink-2">Left out of the score. Its weight is shared among the other responsibilities.</div>;
  if (actual === null || score === null) return <div className="rounded-md bg-canvas p-3 text-[12.5px] text-ink-2">The score appears when a figure is entered. A missing figure is never counted as zero.</div>;
  const raw = line.direction === 'HIGHER' ? (actual / line.target) * 100 : actual <= 0 ? cap : (line.target / actual) * 100;
  const formula = line.direction === 'HIGHER' ? `${n0(actual)} ÷ ${n0(line.target)} × 100` : `${n0(line.target)} ÷ ${n0(actual)} × 100`;
  return (
    <div className="space-y-1.5 rounded-md bg-navy-tint p-3">
      <div className="flex items-baseline justify-between"><span className="text-[12.5px] text-ink-2">Score</span><span className="text-xl font-extrabold text-navy-deep tabular-nums">{n2(score)}</span></div>
      <span className="block h-1.5 overflow-hidden rounded-full bg-white"><span className="block h-full rounded-full bg-navy-deep" style={{ width: `${Math.min(100, (score / cap) * 100)}%` }} /></span>
      <p className="text-[12px] text-ink-2 tabular-nums">{formula} = {n2(raw)}{raw > cap + 1e-9 ? `, capped at ${n0(cap)}` : ''}</p>
      <p className="text-[12px] text-ink-2 tabular-nums">× {n2(effectiveWeight)}% weight = <b className="text-ink">{n2(points)} points</b></p>
    </div>
  );
}

function RatingPicker({ scale, name, value, onChange }: { scale: { label: string; score: number }[]; name: string; value: string; onChange: (v: string) => void }) {
  return (
    <div role="radiogroup" aria-label={`Rating for ${name}`} className="flex flex-wrap gap-1">
      {scale.map((s) => {
        const on = String(s.score) === value;
        return (
          <button key={s.label} type="button" role="radio" aria-checked={on} onClick={() => onChange(on ? '' : String(s.score))}
            className={`rounded-md border px-2.5 py-1 text-[12.5px] font-semibold transition-colors ${on ? 'border-navy-deep bg-navy-deep text-white' : 'border-line bg-white hover:bg-canvas'}`}>
            {s.label} <span className={on ? 'text-white/70' : 'text-ink-2'}>{n0(s.score)}</span>
          </button>
        );
      })}
    </div>
  );
}

function LineEvidence({ list, base, canAdd, onUpload, onRemove }: { list: { id: number; fileName: string; uploadedBy: string }[]; base: string; canAdd: boolean; onUpload: (f: File) => void; onRemove: (id: number) => void }) {
  const input = useRef<HTMLInputElement>(null);
  if (!canAdd && list.length === 0) return null;
  return (
    <div className="flex flex-wrap items-center gap-2">
      {list.map((f) => (
        <span key={f.id} className="inline-flex max-w-full items-center gap-1 rounded-full border border-rule bg-white py-0.5 pr-1 pl-2.5">
          <Paperclip className="size-3.5 shrink-0 text-ink-2" /><a className="link truncate text-[12.5px]" href={`/api${base}/${f.id}`}>{f.fileName}</a>
          {canAdd && <button aria-label={`Remove ${f.fileName}`} onClick={() => onRemove(f.id)} className="rounded-full p-0.5 text-red-ink hover:bg-red-tint"><Trash2 className="size-3.5" /></button>}
        </span>
      ))}
      {canAdd && <>
        <input ref={input} type="file" accept=".pdf,.png,.jpg,.jpeg" className="hidden" aria-label="Choose evidence" onChange={(e) => { const f = e.target.files?.[0]; if (f) onUpload(f); e.target.value = ''; }} />
        <Button look="quiet" className="!px-1.5 !py-0.5 text-[12.5px]" onClick={() => input.current?.click()}><Paperclip className="size-3.5" /> Attach evidence</Button>
      </>}
    </div>
  );
}

// ---- results ----------------------------------------------------------------------------------------------------------

function ScorePanel({ title, note, r, policy, live, busy, estimate }: {
  title: string; note: string; r: ScoreResult; policy: PolicyConfig; live: boolean; busy: boolean; estimate: ScoreResult | null;
}) {
  const bands = [...policy.bands].sort((x, y) => x.min - y.min);
  const used = r.components.filter((c) => c.effectiveWeight > 0);
  return (
    <section className="card overflow-hidden" aria-live="polite">
      <div className="bg-navy-deep p-4 text-white on-dark">
        <div className="flex items-center justify-between"><p className="font-semibold">{title}</p>{live && <span className={`text-[12px] ${busy ? 'text-gold-pill' : 'text-white/60'}`}>{busy ? 'Updating…' : 'Live'}</span>}</div>
        {r.nepi !== null ? <>
          <p className="mt-1 text-[44px] leading-none font-extrabold tabular-nums">{n2(r.nepi)}</p>
          <p className="mt-1 text-gold-pill"><b>{r.category}</b></p>
          {r.recommendation && <p className="text-[12.5px] text-white/75">{r.recommendation}</p>}
        </> : <p className="mt-2 text-white/80">Not complete yet: {r.missing.length} {r.missing.length === 1 ? 'figure is' : 'figures are'} still to be entered.</p>}
      </div>
      <div className="space-y-4 p-4">
        <div>
          <div className="relative flex h-2.5 overflow-hidden rounded-full">
            {bands.map((b, i) => {
              const to = bands[i + 1]?.min ?? 100;
              return <span key={b.category} title={`${b.category}: ${n0(b.min)} and above`} style={{ width: `${to - b.min}%`, opacity: 0.35 + (0.65 * (i + 1)) / bands.length }} className="h-full bg-navy-deep first:rounded-l-full" />;
            })}
          </div>
          {r.nepi !== null && <div className="relative h-0"><span className="absolute -top-4 size-3.5 -translate-x-1/2 rounded-full border-2 border-white bg-gold shadow" style={{ left: `${Math.min(100, r.nepi)}%` }} aria-hidden /></div>}
          <div className="mt-1.5 flex justify-between text-[11px] text-ink-2">{bands.map((b) => <span key={b.category}>{n0(b.min)}</span>)}<span>100</span></div>
        </div>
        <table className="w-full">
          <tbody>
            {used.map((c) => <tr key={c.name}><td className="py-1">{c.name} <span className="text-[12px] text-ink-2">{n0(c.effectiveWeight)}%</span></td><td className="py-1 text-right tabular-nums">{n2(c.score)}</td><td className="w-16 py-1 text-right font-semibold tabular-nums">{n2(c.contribution)}</td></tr>)}
            <tr className="border-t border-rule"><td className="py-1 font-semibold" colSpan={2}>Gross (GEPI)</td><td className="py-1 text-right font-semibold tabular-nums">{n2(r.gepi)}</td></tr>
            <tr><td className="py-1" colSpan={2}>Demerits{r.demeritsApproved > r.dmi ? ` (capped at ${n0(r.demeritCap)})` : ''}</td><td className="py-1 text-right tabular-nums">{r.dmi > 0 ? '−' : ''}{n2(r.dmi)}</td></tr>
            <tr className="border-t border-rule text-base"><td className="py-1 font-bold" colSpan={2}>Net (NEPI)</td><td className="py-1 text-right font-bold tabular-nums">{n2(r.nepi)}</td></tr>
          </tbody>
        </table>
        <HowWorkedOut r={r} />
        {estimate && estimate.nepi !== null && <p className="text-[12.5px] text-ink-2">The employee’s own estimate was {n2(estimate.nepi)}.</p>}
        <p className="text-[12.5px] text-ink-2">{note} The system calculates; people decide. Pending or overturned demerits do not count.</p>
      </div>
    </section>
  );
}

function HowWorkedOut({ r }: { r: ScoreResult }) {
  const lines = r.lines.filter((l) => !l.excluded && l.points !== null);
  const used = r.components.filter((c) => c.contribution !== null);
  const work = r.components[0];
  return (
    <details className="group rounded-md border border-rule">
      <summary className="flex cursor-pointer items-center justify-between px-3 py-2 font-semibold">How it is worked out <ChevronDown className="size-4 transition-transform group-open:rotate-180" /></summary>
      <div className="space-y-2 border-t border-rule px-3 py-2 text-[12.5px] tabular-nums">
        {lines.length > 0 && <p><b>Work performance</b> = sum of the points of each responsibility = {lines.map((l) => n2(l.points)).join(' + ')} = <b>{n2(work.score)}</b></p>}
        {used.length > 0 && r.gepi !== null && <p><b>GEPI</b> = {used.map((c) => `${n2(c.score)} × ${n0(c.effectiveWeight)}%`).join(' + ')} = <b>{n2(r.gepi)}</b></p>}
        <p><b>DMI</b> = approved demerits {n2(r.demeritsApproved)}, at most {n0(r.demeritCap)} = <b>{n2(r.dmi)}</b></p>
        {r.gepi !== null && <p><b>NEPI</b> = GEPI − DMI = {n2(r.gepi)} − {n2(r.dmi)} = <b>{n2(r.nepi)}</b></p>}
        {r.lines.some((l) => l.excluded) && <p>Responsibilities left out as approved exceptions do not count; the others’ weights are scaled up to 100%.</p>}
        {r.components.some((c) => c.effectiveWeight === 0) && <p>A part this appraisal does not use passes its weight to the others in proportion.</p>}
      </div>
    </details>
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
      <p className="text-[12.5px] text-ink-2">Only for an established breach of an approved procedure that the employee is responsible for. The employee can respond before the reviewing officer decides. A breach already penalised elsewhere must not be counted again.</p>
      {a.demerits.length === 0 ? <p className="text-ink-2">None.</p> : (
        <table className="w-full"><thead><tr><th className="th">Date</th><th className="th">Breach</th><th className="th">Severity</th><th className="th num">Points</th><th className="th">Status</th><th className="th" /></tr></thead>
          <tbody>{a.demerits.map((d) => (
            <tr key={d.id} className="align-top">
              <td className="td whitespace-nowrap">{showDate(d.eventDate)}</td>
              <td className="td"><p>{d.description}</p><p className="text-[12.5px] text-ink-2">Proposed by {d.proposedBy}</p>
                {d.employeeResponse ? <p className="mt-1 text-[12.5px]">Employee’s response: {d.employeeResponse}</p>
                  : d.status === 'PROPOSED' && <p className="mt-1 text-[12.5px] text-ink-2">No response from the employee yet.</p>}
                {d.decisionNote && <p className="mt-1 text-[12.5px]">Decision by {d.decidedBy}: {d.decisionNote}</p>}</td>
              <td className="td">{a.policy.severities.find((s) => s.code === d.severity)?.name ?? d.severity}</td>
              <td className="td num">{n2(d.points)}</td>
              <td className="td"><Badge tone={d.status === 'APPROVED' ? 'red' : d.status === 'OVERTURNED' ? 'grey' : 'amber'}>{d.status === 'PROPOSED' ? 'Awaiting decision' : words(d.status)}</Badge></td>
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
      <AreaField label="The established breach and the evidence for it" hint="Say which procedure was breached and where the evidence is. Missing evidence means no demerit." required maxLength={4000} value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} />
      <SelectField label="Severity" required value={f.severity} onChange={(e) => setF({ ...f, severity: e.target.value })}>
        <option value="">Choose…</option>{a.policy.severities.map((s) => <option key={s.code} value={s.code}>{s.name}: {n0(s.points)} {s.points === 1 ? 'point' : 'points'}</option>)}
      </SelectField>
      <p className="text-[12.5px] text-ink-2">Nothing is deducted until the reviewing officer approves the demerit. All demerits together deduct at most {n0(a.policy.demeritCap)} points.</p>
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
