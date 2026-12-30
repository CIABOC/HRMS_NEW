import { useQuery } from '@tanstack/react-query';
import { Download } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, type Career, type Employee, type IncrementDecision, type IncrementRow, type PerformanceReport, type Pri } from '../../api';
import { showTime, useCan, useMe, useSave, words } from '../../lib';
import { AreaField, Badge, Button, CheckField, Empty, FormDialog, Issues, Loading, Page, SelectField, Tabs, TextField } from '../../ui';
import { AppraisalBadge, n2, num, rs, str, usePeriods } from './shared';

type Tab = 'increments' | 'promotion' | 'report';

/** Decision support for increments and promotions. The system calculates; the competent authority decides. */
export default function Careers() {
  const can = useCan();
  const periods = usePeriods();
  const [tab, setTab] = useState<Tab>('increments');
  const [periodId, setPeriodId] = useState<number | null>(null);
  if (periods.isPending) return <Loading />;
  if (periods.isError) return <Empty>The periods could not be loaded.</Empty>;
  const pid = periodId ?? periods.data[0]?.id ?? null;
  const picker = (
    <select aria-label="Period" className="input !w-auto" value={pid ?? ''} onChange={(e) => setPeriodId(Number(e.target.value))}>
      {periods.data.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
    </select>
  );
  const tabs: [Tab, string][] = [['increments', 'Salary increments']];
  if (can('PERFORMANCE_MANAGE')) tabs.push(['promotion', 'Promotion readiness'], ['report', 'Period report']);
  return (
    <Page title="Increments and promotions" actions={tab !== 'promotion' && picker}>
      <Tabs tabs={tabs} value={tab} onChange={setTab} />
      {pid === null && tab !== 'promotion' ? <Empty>Add an appraisal period first.</Empty> : <>
        {tab === 'increments' && <Increments periodId={pid!} />}
        {tab === 'promotion' && <Promotion />}
        {tab === 'report' && <Report periodId={pid!} />}
      </>}
    </Page>
  );
}

// ---- increments -------------------------------------------------------------------------------------------------------

function Increments({ periodId }: { periodId: number }) {
  const can = useCan();
  const list = useQuery({ queryKey: ['perf', 'increments', periodId], queryFn: () => api.get<IncrementRow[]>(`/performance/periods/${periodId}/increments`) });
  const [prepare, setPrepare] = useState<IncrementRow | null>(null);
  const [decide, setDecide] = useState<IncrementRow | null>(null);
  const me = useMe();
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>{list.error.message}</Empty>;
  const tick = (v: boolean | null | undefined) => (v === null || v === undefined ? <Badge tone="grey">Not recorded</Badge> : v ? <Badge tone="green">Yes</Badge> : <Badge tone="red">No</Badge>);
  return (
    <div className="space-y-3">
      <p className="text-ink-2">An increment is earned when <b>P</b> performance (NEPI at or above the threshold), <b>E</b> the efficiency bar, <b>R</b> the other service requirements, and <b>A</b> the competent authority’s approval are all satisfied. Performance supports eligibility; the prescribed amount of the salary scale is not changed. An increment is never withheld automatically.</p>
      {list.data.length === 0 ? <Empty>No final appraisals in this period yet.</Empty> : (
        <div className="card overflow-x-auto">
          <table className="w-full min-w-[1000px]">
            <thead><tr><th className="th">Employee</th><th className="th num">NEPI</th><th className="th" title="Performance: NEPI at or above the threshold">P performance</th><th className="th" title="Efficiency bar passed or not applicable">E efficiency bar</th><th className="th" title="Other service requirements">R service</th>
              <th className="th num">Current basic</th><th className="th num">Increment</th><th className="th" title="Approval of the competent authority">A authority’s decision</th><th className="th num">New basic</th><th className="th" /></tr></thead>
            <tbody>{list.data.map((r) => (
              <tr key={r.appraisalId} className="align-top hover:bg-canvas">
                <td className="td"><Link className="link font-semibold" to={`/performance/${r.appraisalId}`}>{r.employeeNo} {r.employeeName}</Link><p className="text-[12.5px] text-ink-2">{r.category}: {r.recommendation}</p></td>
                <td className="td num font-semibold">{n2(r.nepi)}</td><td className="td">{tick(r.performanceOk)}</td>
                <td className="td">{tick(r.increment?.efficiencyBarOk)}</td><td className="td">{tick(r.increment?.serviceOk)}</td>
                <td className="td num">{rs(r.increment?.currentBasic)}</td><td className="td num">{rs(r.increment?.incrementAmount)}</td>
                <td className="td">{r.increment ? <Badge tone={r.increment.decision === 'APPROVED' ? 'green' : r.increment.decision === 'PENDING' ? 'amber' : 'red'}>{words(r.increment.decision)}</Badge> : <Badge tone="grey">Not prepared</Badge>}
                  {r.increment?.decisionReason && <p className="text-[12.5px] text-ink-2">{r.increment.decisionReason}</p>}</td>
                <td className="td num font-semibold">{rs(r.newBasic)}</td>
                <td className="td space-x-1 text-right whitespace-nowrap">
                  {can('PERFORMANCE_MANAGE') && (!r.increment || r.increment.decision === 'PENDING') && <Button look="quiet" className="!py-0" onClick={() => setPrepare(r)}>{r.increment ? 'Revise' : 'Prepare'}</Button>}
                  {can('PERFORMANCE_DECIDE') && r.increment?.decision === 'PENDING' && r.increment.preparedBy.toLowerCase() !== me.username.toLowerCase() && <Button look="quiet" className="!py-0" onClick={() => setDecide(r)}>Decide</Button>}
                </td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
      {prepare && <PrepareDialog row={prepare} onClose={() => setPrepare(null)} />}
      {decide && <DecideDialog row={decide} onClose={() => setDecide(null)} />}
    </div>
  );
}

function PrepareDialog({ row, onClose }: { row: IncrementRow; onClose: () => void }) {
  const i = row.increment;
  const [f, setF] = useState({ currentBasic: str(i?.currentBasic), incrementAmount: str(i?.incrementAmount), efficiencyBarOk: i?.efficiencyBarOk ?? false, serviceOk: i?.serviceOk ?? false });
  const save = useSave(() => api.put(`/performance/appraisals/${row.appraisalId}/increment`, { ...f, currentBasic: num(f.currentBasic), incrementAmount: num(f.incrementAmount) }),
    'Increment prepared. Someone else with authority decides it.', onClose);
  const next = (num(f.currentBasic) ?? 0) + (num(f.incrementAmount) ?? 0);
  return (
    <FormDialog title={`Prepare the increment: ${row.employeeNo} ${row.employeeName}`} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <p>NEPI {n2(row.nepi)} ({row.category}). Performance requirement: {row.performanceOk ? 'satisfied' : 'not satisfied'}.</p>
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="Current monthly basic salary (Rs.)" type="number" step="0.01" min="0" required value={f.currentBasic} onChange={(e) => setF({ ...f, currentBasic: e.target.value })} />
        <TextField label="Prescribed increment (Rs.)" type="number" step="0.01" min="0" required value={f.incrementAmount} onChange={(e) => setF({ ...f, incrementAmount: e.target.value })} />
      </div>
      <CheckField label="E: the efficiency bar is passed or not applicable" checked={f.efficiencyBarOk} onChange={(e) => setF({ ...f, efficiencyBarOk: e.target.checked })} />
      <CheckField label="R: the other service requirements are satisfied" checked={f.serviceOk} onChange={(e) => setF({ ...f, serviceOk: e.target.checked })} />
      <p className="text-ink-2">If approved, the new monthly basic salary will be {rs(next)}.</p>
    </FormDialog>
  );
}

function DecideDialog({ row, onClose }: { row: IncrementRow; onClose: () => void }) {
  const i = row.increment!;
  const [f, setF] = useState({ decision: '' as IncrementDecision | '', reason: '', authorityRef: '' });
  const save = useSave(() => api.post(`/performance/appraisals/${row.appraisalId}/increment/decision`, f), 'Decision recorded.', onClose);
  const allMet = i.performanceOk && i.efficiencyBarOk && i.serviceOk;
  return (
    <FormDialog title={`Decide the increment: ${row.employeeNo} ${row.employeeName}`} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending || !f.decision} action="Record decision">
      <ul className="space-y-0.5">
        <li>P, performance: {i.performanceOk ? 'satisfied' : 'not satisfied'} (NEPI {n2(row.nepi)})</li>
        <li>E, efficiency bar: {i.efficiencyBarOk ? 'satisfied' : 'not satisfied'}</li>
        <li>R, service requirements: {i.serviceOk ? 'satisfied' : 'not satisfied'}</li>
        <li>{rs(i.currentBasic)} + {rs(i.incrementAmount)} = <b>{rs((i.currentBasic ?? 0) + (i.incrementAmount ?? 0))}</b>; prepared by {i.preparedBy}</li>
      </ul>
      {!allMet && <Issues list={['Not every requirement is satisfied. Approving needs a recorded reason.']} />}
      <SelectField label="Decision" required value={f.decision} onChange={(e) => setF({ ...f, decision: e.target.value as IncrementDecision })}>
        <option value="">Choose…</option><option value="APPROVED">Approve</option><option value="WITHHELD">Withhold</option><option value="DEFERRED">Defer</option>
      </SelectField>
      <AreaField label="Reasons" required={f.decision !== 'APPROVED' || !allMet} value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} />
      <TextField label="Authority reference" maxLength={120} value={f.authorityRef} onChange={(e) => setF({ ...f, authorityRef: e.target.value })} />
    </FormDialog>
  );
}

// ---- promotion readiness ----------------------------------------------------------------------------------------------

function Promotion() {
  const employees = useQuery({ queryKey: ['employees'], queryFn: () => api.get<Employee[]>('/employees') });
  const [employeeId, setEmployeeId] = useState<number | null>(null);
  return (
    <div className="space-y-4">
      <SelectField label="Employee" value={employeeId ?? ''} onChange={(e) => setEmployeeId(e.target.value ? Number(e.target.value) : null)} wrap="max-w-md">
        <option value="">Choose…</option>
        {(employees.data ?? []).filter((e) => e.active).map((e) => <option key={e.id} value={e.id}>{e.employeeNo} {e.nameWithInitials}</option>)}
      </SelectField>
      {employeeId && <CareerPanel key={employeeId} employeeId={employeeId} />}
    </div>
  );
}

function CareerPanel({ employeeId }: { employeeId: number }) {
  const career = useQuery({ queryKey: ['perf', 'career', employeeId], queryFn: () => api.get<Career>(`/performance/careers/${employeeId}`) });
  const [f, setF] = useState({ scheme: '', qualifications: '', experience: '', merit: '', notes: '' });
  const [result, setResult] = useState<{ pri: Pri; cautions: string[] } | null>(null);
  const calc = useSave((save: boolean) => api.post<{ pri: Pri; cautions: string[] }>(`/performance/careers/${employeeId}/pri`, {
    ...f, qualifications: num(f.qualifications), experience: num(f.experience), merit: num(f.merit), save,
  }), null, (r, save) => { setResult(r); if (save) setF({ ...f, notes: '' }); });
  if (career.isPending) return <Loading />;
  if (career.isError) return <Empty>{career.error.message}</Empty>;
  const c = career.data;
  const w = c.priWeights;
  return (
    <div className="grid gap-4 xl:grid-cols-2">
      <section className="card space-y-3 p-4">
        <h2 className="text-lg font-bold">Career Performance Index</h2>
        {c.cpi.periods.length === 0 ? <p className="text-ink-2">No final appraisals yet.</p> : <>
          <table className="w-full"><thead><tr><th className="th">Period</th><th className="th num">NEPI</th><th className="th num">Weight</th><th className="th num">Contribution</th></tr></thead>
            <tbody>{c.cpi.periods.map((p) => (
              <tr key={p.period}><td className="td">{p.period} {p.belowMinimum && <Badge tone="red">Below {n2(c.cpi.minimum)}</Badge>}</td><td className="td num">{n2(p.nepi)}</td><td className="td num">{n2(p.weight)}%</td><td className="td num">{n2(p.contribution)}</td></tr>
            ))}
              <tr className="font-bold"><td className="td" colSpan={3}>CPI (weighted)</td><td className="td num">{n2(c.cpi.cpi)}</td></tr>
              <tr><td className="td text-ink-2" colSpan={3}>Simple average, for comparison</td><td className="td num text-ink-2">{n2(c.cpi.simpleAverage)}</td></tr>
            </tbody></table>
          <p className="text-[12.5px] text-ink-2">{c.cpi.periods.length} of the {c.cpi.periodsExpected} periods of the scheme; later years weigh more. A high average cannot override the minimum required in each year.</p>
        </>}
        {c.assessments.length > 0 && <>
          <h3 className="font-semibold">Recorded assessments</h3>
          <ul className="space-y-1">{c.assessments.map((a) => <li key={a.id}><b>{a.scheme}</b>: CPI {n2(a.cpi)}, PRI {n2(a.pri)} <span className="text-ink-2">by {a.assessedBy}, {showTime(a.assessedAt)}</span>{a.notes && <p className="text-[12.5px]">{a.notes}</p>}</li>)}</ul>
        </>}
      </section>
      <section className="card space-y-3 p-4">
        <h2 className="text-lg font-bold">Promotion Readiness Index</h2>
        <p className="text-ink-2">Only where an approved merit-based scheme allows a numerical assessment. PRI = {w.career}% C + {w.qualifications}% Q + {w.experience}% E + {w.merit}% M.</p>
        <TextField label="Promotion scheme or post" maxLength={250} value={f.scheme} onChange={(e) => setF({ ...f, scheme: e.target.value })} />
        <div className="grid gap-4 sm:grid-cols-3">
          <TextField label="Q: qualifications and competencies" type="number" min="0" max="100" step="any" value={f.qualifications} onChange={(e) => setF({ ...f, qualifications: e.target.value })} />
          <TextField label="E: experience and service" type="number" min="0" max="100" step="any" value={f.experience} onChange={(e) => setF({ ...f, experience: e.target.value })} />
          <TextField label="M: merit assessment" type="number" min="0" max="100" step="any" value={f.merit} onChange={(e) => setF({ ...f, merit: e.target.value })} />
        </div>
        <AreaField label="Notes" value={f.notes} onChange={(e) => setF({ ...f, notes: e.target.value })} />
        <div className="flex gap-2"><Button onClick={() => calc.mutate(false)} disabled={calc.isPending}>Calculate</Button>
          <Button look="primary" onClick={() => calc.mutate(true)} disabled={calc.isPending || !f.scheme}>Calculate and record</Button></div>
        {result && <>
          <table className="w-full"><tbody>{result.pri.parts.map((p) => <tr key={p.name}><td className="td">{p.name}</td><td className="td num">{n2(p.weight)}%</td><td className="td num">{n2(p.score)}</td><td className="td num">{n2(p.contribution)}</td></tr>)}
            <tr className="text-lg font-bold"><td className="td" colSpan={3}>PRI</td><td className="td num">{n2(result.pri.pri)}</td></tr></tbody></table>
          <ul className="list-disc space-y-1 pl-5 text-[12.5px] text-ink-2">{result.cautions.map((x) => <li key={x}>{x}</li>)}</ul>
        </>}
      </section>
    </div>
  );
}

// ---- report -----------------------------------------------------------------------------------------------------------

function Report({ periodId }: { periodId: number }) {
  const can = useCan();
  const r = useQuery({ queryKey: ['perf', 'report', periodId], queryFn: () => api.get<PerformanceReport>(`/performance/periods/${periodId}/report`) });
  if (r.isPending) return <Loading />;
  if (r.isError) return <Empty>{r.error.message}</Empty>;
  const max = Math.max(1, ...Object.values(r.data.byCategory));
  return (
    <div className="space-y-4">
      <div className="grid gap-4 md:grid-cols-3">
        <div className="card p-4"><p className="text-ink-2">Appraisals</p><p className="text-3xl font-extrabold tabular-nums">{r.data.rows.length}</p>
          <p className="text-ink-2">Average NEPI {n2(r.data.averageNepi)}</p></div>
        <div className="card p-4"><p className="mb-1 font-semibold">By status</p>{Object.entries(r.data.byStatus).filter(([, n]) => n > 0).map(([s, n]) => <p key={s} className="flex justify-between"><span>{words(s)}</span><span className="tabular-nums">{n}</span></p>)}</div>
        <div className="card p-4"><p className="mb-1 font-semibold">By category</p>{Object.entries(r.data.byCategory).map(([c, n]) => (
          <div key={c} className="grid grid-cols-[130px_1fr_30px] items-center gap-2"><span>{c}</span><span className="h-2.5 rounded bg-navy-deep" style={{ width: `${(n / max) * 100}%` }} /><span className="text-right tabular-nums">{n}</span></div>
        ))}</div>
      </div>
      <div className="flex justify-end">{can('EXPORT') && <a className="inline-flex items-center gap-1.5 rounded-md border border-line bg-white px-3 py-1.5 font-semibold hover:bg-canvas" href={`/api/performance/periods/${periodId}/report.csv`}><Download className="size-4" /> Export CSV</a>}</div>
      <div className="card overflow-x-auto"><table className="w-full">
        <thead><tr><th className="th">Employee</th><th className="th">Status</th><th className="th num">NEPI</th><th className="th">Category</th><th className="th">Supervisor</th><th className="th">Reviewing officer</th></tr></thead>
        <tbody>{r.data.rows.map((x) => <tr key={x.appraisalId} className="hover:bg-canvas"><td className="td"><Link className="link" to={`/performance/${x.appraisalId}`}>{x.employeeNo} {x.employeeName}</Link></td>
          <td className="td"><AppraisalBadge status={x.status} /></td><td className="td num">{n2(x.nepi)}</td><td className="td">{x.category ?? '–'}</td><td className="td">{x.supervisor}</td><td className="td">{x.reviewer}</td></tr>)}</tbody>
      </table></div>
    </div>
  );
}
