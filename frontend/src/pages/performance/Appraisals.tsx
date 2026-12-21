import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, query, type AppraisalSummary, type AppraisalView, type Employee, type Officer } from '../../api';
import { useI18n } from '../../i18n';
import { useCan, useSave, words } from '../../lib';
import { Badge, Button, Empty, FormDialog, Loading, Page, SelectField, Tabs } from '../../ui';
import { AppraisalBadge, n2, useKpiSets, usePeriods } from './shared';

/** Appraisals the user takes part in, and those of the units an HR officer is responsible for. */
export default function Appraisals() {
  const { t } = useI18n();
  const can = useCan();
  const periods = usePeriods();
  const [periodId, setPeriodId] = useState<number | ''>('');
  const [view, setView] = useState<'todo' | 'mine' | 'all'>('todo');
  const [open, setOpen] = useState(false);
  const list = useQuery({
    queryKey: ['perf', 'appraisals', periodId],
    queryFn: () => api.get<AppraisalSummary[]>('/performance/appraisals' + query({ periodId: periodId || null })),
  });
  if (list.isPending || periods.isPending) return <Loading />;
  if (list.isError || periods.isError) return <Empty>The appraisals could not be loaded.</Empty>;
  const rows = list.data.filter((a) => view === 'all' || (view === 'todo' ? a.actionNeeded : a.parts.some((p) => p !== 'HR' && p !== 'DECIDER')));
  return (
    <Page title={t('Performance appraisals')} actions={<>
      <select aria-label="Period" className="input !w-auto" value={periodId} onChange={(e) => setPeriodId(e.target.value ? Number(e.target.value) : '')}>
        <option value="">All periods</option>
        {periods.data.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
      </select>
      {can('PERFORMANCE_MANAGE') && <Button look="primary" onClick={() => setOpen(true)}><Plus className="size-4" /> Open an appraisal</Button>}
    </>}>
      <Tabs tabs={[['todo', `Waiting for me (${list.data.filter((a) => a.actionNeeded).length})`], ['mine', 'Mine, as employee, supervisor or reviewer'], ['all', 'All I can see']]}
        value={view} onChange={setView} />
      {rows.length === 0 ? <Empty>No appraisals here.</Empty> : (
        <div className="card overflow-x-auto">
          <table className="w-full">
            <thead><tr>
              <th className="th">Employee</th><th className="th">Period</th><th className="th">Supervisor</th><th className="th">Reviewing officer</th>
              <th className="th">Status</th><th className="th num">NEPI</th><th className="th">Category</th><th className="th">My part</th>
            </tr></thead>
            <tbody>{rows.map((a) => (
              <tr key={a.id} className="hover:bg-canvas">
                <td className="td"><Link className="link font-semibold" to={`/performance/${a.id}`}>{a.employeeNo} {a.employeeName}</Link></td>
                <td className="td">{a.period}</td><td className="td">{a.supervisor}</td><td className="td">{a.reviewer}</td>
                <td className="td"><AppraisalBadge status={a.status} /> {a.actionNeeded && <Badge tone="gold">Action needed</Badge>}</td>
                <td className="td num">{n2(a.nepi)}</td><td className="td">{a.category ?? '–'}</td>
                <td className="td text-ink-2">{a.parts.map((p) => (p === 'HR' ? 'HR' : words(p))).join(', ')}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
      {open && <OpenDialog onClose={() => setOpen(false)} />}
    </Page>
  );
}

function OpenDialog({ onClose }: { onClose: () => void }) {
  const navigate = useNavigate();
  const periods = usePeriods();
  const sets = useKpiSets();
  const employees = useQuery({ queryKey: ['employees'], queryFn: () => api.get<Employee[]>('/employees') });
  const officers = useQuery({ queryKey: ['perf', 'officers'], queryFn: () => api.get<Officer[]>('/performance/officers') });
  const [f, setF] = useState({ periodId: '', employeeId: '', supervisor: '', reviewer: '', kpiSetId: '' });
  const save = useSave(() => api.post<AppraisalView>('/performance/appraisals', {
    periodId: Number(f.periodId), employeeId: Number(f.employeeId), supervisor: f.supervisor, reviewer: f.reviewer, kpiSetId: f.kpiSetId ? Number(f.kpiSetId) : null,
  }), 'Appraisal opened.', (a) => navigate(`/performance/${a.id}`));
  const others = (officers.data ?? []).filter((o) => String(o.employeeId) !== f.employeeId);
  return (
    <FormDialog title="Open an appraisal" onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action="Open">
      <SelectField label="Period" required value={f.periodId} onChange={(e) => setF({ ...f, periodId: e.target.value })}>
        <option value="">Choose…</option>
        {(periods.data ?? []).filter((p) => p.status !== 'CLOSED').map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
      </SelectField>
      <SelectField label="Employee" required value={f.employeeId} onChange={(e) => setF({ ...f, employeeId: e.target.value })}>
        <option value="">Choose…</option>
        {(employees.data ?? []).filter((e) => e.active).map((e) => <option key={e.id} value={e.id}>{e.employeeNo} {e.nameWithInitials}</option>)}
      </SelectField>
      <div className="grid gap-4 sm:grid-cols-2">
        <SelectField label="Supervisor (appraising officer)" required value={f.supervisor} onChange={(e) => setF({ ...f, supervisor: e.target.value })}>
          <option value="">Choose…</option>
          {others.map((o) => <option key={o.username} value={o.username}>{o.displayName} ({o.username})</option>)}
        </SelectField>
        <SelectField label="Reviewing officer" required value={f.reviewer} onChange={(e) => setF({ ...f, reviewer: e.target.value })}>
          <option value="">Choose…</option>
          {others.filter((o) => o.username !== f.supervisor).map((o) => <option key={o.username} value={o.username}>{o.displayName} ({o.username})</option>)}
        </SelectField>
      </div>
      <SelectField label="Start from a KPI set" hint="Optional. The goals can still be changed before both sides agree them." value={f.kpiSetId}
        onChange={(e) => setF({ ...f, kpiSetId: e.target.value })}>
        <option value="">None: plan the goals from scratch</option>
        {(sets.data ?? []).filter((s) => s.active).map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
      </SelectField>
      <p className="text-[12.5px] text-ink-2">Supervisors and reviewing officers need a user account. Link employees to their accounts in Users so they can take part themselves; otherwise HR acts for them.</p>
    </FormDialog>
  );
}
