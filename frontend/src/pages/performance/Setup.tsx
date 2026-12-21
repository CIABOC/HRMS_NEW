import { useQuery } from '@tanstack/react-query';
import { Plus, Trash2 } from 'lucide-react';
import { useState } from 'react';
import {
  api, type Component, type Criterion, type Direction, type Kpi, type KpiSet, type Measure, type Objective, type Period, type PolicyConfig, type PolicyVersion,
} from '../../api';
import { showDate, showTime, today, useCan, useSave, useSnapshot, words } from '../../lib';
import { AreaField, Badge, Button, CheckField, Empty, FormDialog, Loading, Page, SelectField, Tabs, TextField } from '../../ui';
import { measureLabel, n0, num, str, useCriteria, useKpiSets, useKpis, usePeriods, usePolicies } from './shared';

type Tab = 'kpis' | 'criteria' | 'sets' | 'rules' | 'periods';

/** Everything officers can change without a programmer: KPIs, criteria, KPI sets, scoring rules and periods. */
export default function Setup() {
  const [tab, setTab] = useState<Tab>('kpis');
  return (
    <Page title="Performance setup">
      <Tabs tabs={[['kpis', 'KPI library'], ['criteria', 'Behaviour and development criteria'], ['sets', 'KPI sets'], ['rules', 'Scoring rules'], ['periods', 'Periods and objectives']]}
        value={tab} onChange={setTab} />
      {tab === 'kpis' && <Kpis />}
      {tab === 'criteria' && <Criteria />}
      {tab === 'sets' && <Sets />}
      {tab === 'rules' && <Rules />}
      {tab === 'periods' && <Periods />}
    </Page>
  );
}

const useEdit = () => useCan()('PERFORMANCE_CONFIGURE');

// ---- KPIs -------------------------------------------------------------------------------------------------------------

function Kpis() {
  const list = useKpis();
  const edit = useEdit();
  const [open, setOpen] = useState<Kpi | 'new' | null>(null);
  const [family, setFamily] = useState('');
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>The KPIs could not be loaded.</Empty>;
  const families = [...new Set(list.data.map((k) => k.jobFamily ?? ''))].filter(Boolean).sort();
  const rows = list.data.filter((k) => !family || k.jobFamily === family);
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center gap-2">
        <select aria-label="Job family" className="input !w-auto" value={family} onChange={(e) => setFamily(e.target.value)}>
          <option value="">All job families</option>{families.map((f) => <option key={f}>{f}</option>)}
        </select>
        {edit && <Button look="primary" onClick={() => setOpen('new')}><Plus className="size-4" /> Add a KPI</Button>}
      </div>
      <div className="card overflow-x-auto">
        <table className="w-full">
          <thead><tr><th className="th">Code</th><th className="th">KPI</th><th className="th">Job family</th><th className="th">Measure</th><th className="th">Better when</th>
            <th className="th num">Default target</th><th className="th num">Cap</th><th className="th">Status</th><th className="th" /></tr></thead>
          <tbody>{rows.map((k) => (
            <tr key={k.id} className="hover:bg-canvas">
              <td className="td font-semibold">{k.code}</td><td className="td">{k.name}{k.description && <p className="text-[12.5px] text-ink-2">{k.description}</p>}</td>
              <td className="td">{k.jobFamily ?? '–'}</td><td className="td">{measureLabel[k.measure]}</td><td className="td">{k.direction === 'HIGHER' ? 'Higher' : 'Lower'}</td>
              <td className="td num">{n0(k.defaultTarget)} {k.unitLabel}</td><td className="td num">{n0(k.cap)}</td>
              <td className="td">{k.active ? <Badge tone="green">In use</Badge> : <Badge tone="grey">Retired</Badge>}</td>
              <td className="td num">{edit && <Button look="quiet" className="!py-0" onClick={() => setOpen(k)}>Edit</Button>}</td>
            </tr>
          ))}</tbody>
        </table>
      </div>
      {open && <KpiForm kpi={open === 'new' ? undefined : open} onClose={() => setOpen(null)} />}
    </div>
  );
}

function KpiForm({ kpi, onClose }: { kpi?: Kpi; onClose: () => void }) {
  const [f, setF] = useState({
    code: kpi?.code ?? '', name: kpi?.name ?? '', description: kpi?.description ?? '', jobFamily: kpi?.jobFamily ?? '', measure: kpi?.measure ?? 'NUMBER' as Measure,
    direction: kpi?.direction ?? 'HIGHER' as Direction, unitLabel: kpi?.unitLabel ?? '', defaultTarget: str(kpi?.defaultTarget), cap: str(kpi?.cap), active: kpi?.active ?? true,
  });
  const body = { ...f, defaultTarget: num(f.defaultTarget), cap: num(f.cap) };
  const save = useSave(() => (kpi ? api.put('/performance/kpis/' + kpi.id, body) : api.post('/performance/kpis', body)), 'KPI saved.', onClose);
  return (
    <FormDialog title={kpi ? `Edit ${kpi.code}` : 'New KPI'} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} wide>
      <div className="grid gap-4 sm:grid-cols-[160px_1fr]">
        <TextField label="Code" required maxLength={30} disabled={!!kpi} value={f.code} onChange={(e) => setF({ ...f, code: e.target.value })} />
        <TextField label="Name" required maxLength={250} value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} />
      </div>
      <AreaField label="How it is measured and the evidence expected" value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} />
      <div className="grid gap-4 sm:grid-cols-3">
        <TextField label="Job family" maxLength={120} value={f.jobFamily} onChange={(e) => setF({ ...f, jobFamily: e.target.value })} />
        <SelectField label="Measure" value={f.measure} onChange={(e) => setF({ ...f, measure: e.target.value as Measure })}>
          {Object.entries(measureLabel).map(([k, v]) => <option key={k} value={k}>{v}</option>)}</SelectField>
        <SelectField label="Better when the actual is" value={f.direction} onChange={(e) => setF({ ...f, direction: e.target.value as Direction })}>
          <option value="HIGHER">Higher (actual ÷ target)</option><option value="LOWER">Lower (target ÷ actual)</option></SelectField>
        <TextField label="Unit" maxLength={40} hint="e.g. files, %, days" value={f.unitLabel} onChange={(e) => setF({ ...f, unitLabel: e.target.value })} />
        <TextField label="Default target" type="number" step="any" min="0" value={f.defaultTarget} onChange={(e) => setF({ ...f, defaultTarget: e.target.value })} />
        <TextField label="Score cap" type="number" step="any" min="100" max="200" hint="Empty: the rules’ cap (100)" value={f.cap} onChange={(e) => setF({ ...f, cap: e.target.value })} />
      </div>
      <CheckField label="In use (retired KPIs stay on past appraisals)" checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />
    </FormDialog>
  );
}

// ---- criteria ---------------------------------------------------------------------------------------------------------

function Criteria() {
  const list = useCriteria();
  const edit = useEdit();
  const [open, setOpen] = useState<Criterion | 'new' | null>(null);
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>The criteria could not be loaded.</Empty>;
  return (
    <div className="space-y-3">
      {edit && <Button look="primary" onClick={() => setOpen('new')}><Plus className="size-4" /> Add a criterion</Button>}
      <div className="card overflow-x-auto">
        <table className="w-full">
          <thead><tr><th className="th">Code</th><th className="th">Criterion</th><th className="th">Component</th><th className="th">Status</th><th className="th" /></tr></thead>
          <tbody>{list.data.map((c) => (
            <tr key={c.id} className="hover:bg-canvas"><td className="td font-semibold">{c.code}</td><td className="td">{c.name}{c.description && <p className="text-[12.5px] text-ink-2">{c.description}</p>}</td>
              <td className="td">{words(c.component)}</td><td className="td">{c.active ? <Badge tone="green">In use</Badge> : <Badge tone="grey">Retired</Badge>}</td>
              <td className="td num">{edit && <Button look="quiet" className="!py-0" onClick={() => setOpen(c)}>Edit</Button>}</td></tr>
          ))}</tbody>
        </table>
      </div>
      {open && <CriterionForm c={open === 'new' ? undefined : open} onClose={() => setOpen(null)} />}
    </div>
  );
}

function CriterionForm({ c, onClose }: { c?: Criterion; onClose: () => void }) {
  const [f, setF] = useState({ code: c?.code ?? '', name: c?.name ?? '', description: c?.description ?? '', component: c?.component ?? 'BEHAVIOUR' as Component, active: c?.active ?? true });
  const save = useSave(() => (c ? api.put('/performance/criteria/' + c.id, f) : api.post('/performance/criteria', f)), 'Criterion saved.', onClose);
  return (
    <FormDialog title={c ? `Edit ${c.code}` : 'New criterion'} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <TextField label="Code" required maxLength={30} disabled={!!c} value={f.code} onChange={(e) => setF({ ...f, code: e.target.value })} />
      <TextField label="Name" required maxLength={200} value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} />
      <AreaField label="Description" value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} />
      <SelectField label="Component" value={f.component} onChange={(e) => setF({ ...f, component: e.target.value as Component })}>
        <option value="BEHAVIOUR">Behaviour</option><option value="DEVELOPMENT">Development</option></SelectField>
      <CheckField label="In use" checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />
    </FormDialog>
  );
}

// ---- KPI sets ---------------------------------------------------------------------------------------------------------

function Sets() {
  const list = useKpiSets();
  const kpis = useKpis();
  const criteria = useCriteria();
  const edit = useEdit();
  const [open, setOpen] = useState<KpiSet | 'new' | null>(null);
  if (list.isPending || kpis.isPending || criteria.isPending) return <Loading />;
  if (list.isError || kpis.isError || criteria.isError) return <Empty>The KPI sets could not be loaded.</Empty>;
  const kpi = new Map(kpis.data.map((k) => [k.id, k]));
  const crit = new Map(criteria.data.map((c) => [c.id, c]));
  return (
    <div className="space-y-3">
      <p className="text-ink-2">A KPI set is a starting point for the goals of a job: when an appraisal opens, its KPIs, weights and targets are copied in and can still be adjusted.</p>
      {edit && <Button look="primary" onClick={() => setOpen('new')}><Plus className="size-4" /> Add a KPI set</Button>}
      <div className="grid gap-3 lg:grid-cols-2">
        {list.data.map((s) => (
          <div key={s.id} className="card p-4">
            <div className="flex items-start justify-between gap-2">
              <div><h3 className="font-bold">{s.name}</h3><p className="text-ink-2">{s.jobFamily}</p></div>
              <div className="flex items-center gap-2">{!s.active && <Badge tone="grey">Retired</Badge>}{edit && <Button look="quiet" onClick={() => setOpen(s)}>Edit</Button>}</div>
            </div>
            <ul className="mt-2 space-y-0.5">{s.items.map((i) => (
              <li key={i.id} className="flex justify-between gap-2"><span>{i.kpiId ? kpi.get(i.kpiId)?.name : `${crit.get(i.criterionId!)?.name} (${words(crit.get(i.criterionId!)?.component ?? '')})`}</span>
                <span className="tabular-nums text-ink-2">{n0(i.weight)}%{i.target !== null ? `, target ${n0(i.target)}` : ''}</span></li>
            ))}</ul>
          </div>
        ))}
      </div>
      {open && <SetForm s={open === 'new' ? undefined : open} kpis={kpis.data} criteria={criteria.data} onClose={() => setOpen(null)} />}
    </div>
  );
}

function SetForm({ s, kpis, criteria, onClose }: { s?: KpiSet; kpis: Kpi[]; criteria: Criterion[]; onClose: () => void }) {
  const [f, setF] = useState({ name: s?.name ?? '', jobFamily: s?.jobFamily ?? '', active: s?.active ?? true });
  const [items, setItems] = useState(() => (s?.items ?? []).map((i) => ({ kpiId: i.kpiId, criterionId: i.criterionId, weight: str(i.weight), target: str(i.target) })));
  const body = { ...f, designationId: s?.designationId ?? null, items: items.map((i) => ({ kpiId: i.kpiId, criterionId: i.criterionId, weight: num(i.weight) ?? 0, target: num(i.target) })) };
  const save = useSave(() => (s ? api.put('/performance/kpi-sets/' + s.id, body) : api.post('/performance/kpi-sets', body)), 'KPI set saved.', onClose);
  const total = (pred: (i: (typeof items)[number]) => boolean) => items.filter(pred).reduce((t, i) => t + (Number(i.weight) || 0), 0);
  const compOf = (id: number | null) => criteria.find((c) => c.id === id)?.component;
  const set = (n: number, patch: Partial<(typeof items)[number]>) => setItems(items.map((x, j) => (j === n ? { ...x, ...patch } : x)));
  return (
    <FormDialog title={s ? `Edit ${s.name}` : 'New KPI set'} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} wide>
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="Name" required maxLength={200} value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} />
        <TextField label="Job family" maxLength={120} value={f.jobFamily} onChange={(e) => setF({ ...f, jobFamily: e.target.value })} />
      </div>
      <table className="w-full">
        <thead><tr><th className="th">KPI or criterion</th><th className="th num">Weight %</th><th className="th num">Target</th><th className="th" /></tr></thead>
        <tbody>{items.map((i, n) => (
          <tr key={n}>
            <td className="td"><select aria-label="KPI or criterion" className="input" value={i.kpiId ? `k${i.kpiId}` : i.criterionId ? `c${i.criterionId}` : ''}
              onChange={(e) => { const v = e.target.value; set(n, v.startsWith('k') ? { kpiId: Number(v.slice(1)), criterionId: null } : { kpiId: null, criterionId: Number(v.slice(1)) }); }}>
              <option value="">Choose…</option>
              <optgroup label="KPIs (work performance)">{kpis.filter((k) => k.active || k.id === i.kpiId).map((k) => <option key={k.id} value={`k${k.id}`}>{k.code} {k.name}</option>)}</optgroup>
              <optgroup label="Criteria (behaviour and development)">{criteria.filter((c) => c.active || c.id === i.criterionId).map((c) => <option key={c.id} value={`c${c.id}`}>{c.name} ({words(c.component)})</option>)}</optgroup>
            </select></td>
            <td className="td"><input aria-label="Weight" type="number" step="any" className="input w-24 text-right" value={i.weight} onChange={(e) => set(n, { weight: e.target.value })} /></td>
            <td className="td">{i.kpiId && <input aria-label="Target" type="number" step="any" className="input w-24 text-right" value={i.target} onChange={(e) => set(n, { target: e.target.value })} />}</td>
            <td className="td"><button aria-label="Remove" onClick={() => setItems(items.filter((_, j) => j !== n))} className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button></td>
          </tr>
        ))}</tbody>
      </table>
      <Button look="quiet" onClick={() => setItems([...items, { kpiId: null, criterionId: null, weight: '', target: '' }])}><Plus className="size-4" /> Add a line</Button>
      <p className="text-ink-2">KPI weights {n0(total((i) => !!i.kpiId))} of 100. Behaviour {n0(total((i) => compOf(i.criterionId) === 'BEHAVIOUR'))}, development {n0(total((i) => compOf(i.criterionId) === 'DEVELOPMENT'))}: each used component must total 100.</p>
      <CheckField label="In use" checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />
    </FormDialog>
  );
}

// ---- scoring rules ----------------------------------------------------------------------------------------------------

function Rules() {
  const list = usePolicies();
  const edit = useEdit();
  const [publish, setPublish] = useState(false);
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>The scoring rules could not be loaded.</Empty>;
  const draft = list.data.find((p) => p.status === 'DRAFT');
  const published = list.data.filter((p) => p.status === 'PUBLISHED');
  const latest = published[0];
  return (
    <div className="space-y-4">
      <p className="text-ink-2">The rules are versioned. A period keeps the version it started with, so changing the rules never re-scores past appraisals. The values supplied are illustrative and need formal approval before use.</p>
      {edit && (draft ? <RulesEditor key={draft.id} version={draft} onPublish={() => setPublish(true)} /> : latest && <StartDraft from={latest} />)}
      {published.map((p) => (
        <details key={p.id} className="card p-4" open={!draft && p === latest}>
          <summary className="cursor-pointer font-bold">Version {p.versionNo}, in force from {showDate(p.effectiveFrom)} <span className="font-normal text-ink-2">published by {p.publishedBy}, {showTime(p.publishedAt)}</span></summary>
          {p.note && <p className="mt-2">{p.note}</p>}
          <RulesView c={p.config} />
        </details>
      ))}
      {publish && draft && <PublishDialog onClose={() => setPublish(false)} />}
    </div>
  );
}

function StartDraft({ from }: { from: PolicyVersion }) {
  const save = useSave(() => api.put('/performance/policies/draft', { config: from.config, note: null }), 'Draft started from the current rules.');
  return <Button look="primary" onClick={() => save.mutate(undefined)} disabled={save.isPending}>Change the rules (start a draft)</Button>;
}

function RulesView({ c }: { c: PolicyConfig }) {
  return (
    <div className="mt-3 grid gap-4 md:grid-cols-2">
      <dl className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-1">
        <dt>Work / behaviour / development</dt><dd className="tabular-nums">{n0(c.workWeight)} / {n0(c.behaviourWeight)} / {n0(c.developmentWeight)}</dd>
        <dt>Score cap</dt><dd className="tabular-nums">{n0(c.scoreCap)}</dd>
        <dt>Demerit cap</dt><dd className="tabular-nums">{n0(c.demeritCap)}</dd>
        <dt>Minimum NEPI for an increment</dt><dd className="tabular-nums">{n0(c.incrementMinNepi)}</dd>
        <dt>CPI weights, oldest to latest</dt><dd className="tabular-nums">{c.cpiWeights.map(n0).join(' / ')}</dd>
        <dt>Minimum NEPI each year for promotion</dt><dd className="tabular-nums">{n0(c.cpiMinYearNepi)}</dd>
        <dt>PRI weights C / Q / E / M</dt><dd className="tabular-nums">{[c.priWeights.career, c.priWeights.qualifications, c.priWeights.experience, c.priWeights.merit].map(n0).join(' / ')}</dd>
      </dl>
      <div className="space-y-2">
        <p><b>Categories:</b> {[...c.bands].sort((a, b) => b.min - a.min).map((b) => `${b.category} ≥ ${n0(b.min)}`).join('; ')}</p>
        <p><b>Demerit severities:</b> {c.severities.map((s) => `${s.name} ${n0(s.points)}`).join('; ')}</p>
        <p><b>Rating scale:</b> {c.ratingScale.map((r) => `${r.label} ${n0(r.score)}`).join('; ')}</p>
      </div>
    </div>
  );
}

function RulesEditor({ version, onPublish }: { version: PolicyVersion; onPublish: () => void }) {
  const [c, setC] = useState<PolicyConfig>(version.config);
  const [note, setNote] = useState(version.note ?? '');
  const save = useSave(() => api.put('/performance/policies/draft', { config: c, note }), 'Draft saved.');
  const discard = useSave(() => api.del('/performance/policies/draft'), 'Draft discarded.');
  const numField = (label: string, key: keyof PolicyConfig, hint?: string) => (
    <TextField label={label} hint={hint} type="number" step="any" required value={str(c[key] as number)} onChange={(e) => setC({ ...c, [key]: Number(e.target.value) })} />
  );
  return (
    <section className="card space-y-4 border-2 border-gold-bar p-4">
      <div className="flex flex-wrap items-center justify-between gap-2"><h3 className="text-lg font-bold">Draft version {version.versionNo}</h3>
        <div className="flex gap-2"><Button look="danger" onClick={() => discard.mutate(undefined)}>Discard</Button><Button onClick={() => save.mutate(undefined)} disabled={save.isPending}>Save draft</Button>
          <Button look="primary" onClick={onPublish}>Publish…</Button></div></div>
      <div className="grid gap-4 sm:grid-cols-3">
        {numField('Work performance weight', 'workWeight')}{numField('Behaviour weight', 'behaviourWeight')}{numField('Development weight', 'developmentWeight')}
        {numField('Score cap', 'scoreCap', '100 to 200')}{numField('Demerit cap (points)', 'demeritCap')}{numField('Minimum NEPI for an increment', 'incrementMinNepi')}
        {numField('Minimum NEPI each year for promotion', 'cpiMinYearNepi')}
        <TextField label="CPI weights, oldest to latest" hint="Comma-separated, e.g. 10, 15, 20, 25, 30" value={c.cpiWeights.join(', ')}
          onChange={(e) => setC({ ...c, cpiWeights: e.target.value.split(',').map((x) => Number(x.trim())).filter((x) => !Number.isNaN(x)) })} />
      </div>
      <fieldset className="grid gap-4 sm:grid-cols-4"><legend className="mb-1 font-semibold">Promotion Readiness Index weights (total 100)</legend>
        {(['career', 'qualifications', 'experience', 'merit'] as const).map((k) => (
          <TextField key={k} label={words(k)} type="number" step="any" value={str(c.priWeights[k])} onChange={(e) => setC({ ...c, priWeights: { ...c.priWeights, [k]: Number(e.target.value) } })} />
        ))}
      </fieldset>
      <ListEditor title="Categories (NEPI from the lower limit up)" rows={c.bands} onChange={(bands) => setC({ ...c, bands })} blank={{ min: 0, category: '', recommendation: '' }}
        cols={[['min', 'Lower limit', 'number'], ['category', 'Category', 'text'], ['recommendation', 'Recommendation', 'text']]} />
      <ListEditor title="Demerit severities" rows={c.severities} onChange={(severities) => setC({ ...c, severities })} blank={{ code: '', name: '', points: 0 }}
        cols={[['code', 'Code', 'text'], ['name', 'Name', 'text'], ['points', 'Points', 'number']]} />
      <ListEditor title="Rating scale (behaviour and development)" rows={c.ratingScale} onChange={(ratingScale) => setC({ ...c, ratingScale })} blank={{ label: '', score: 0 }}
        cols={[['label', 'Label', 'text'], ['score', 'Score', 'number']]} />
      <AreaField label="What changed and why" value={note} onChange={(e) => setNote(e.target.value)} />
    </section>
  );
}

function ListEditor<T extends Record<string, string | number>>({ title, rows, onChange, blank, cols }: {
  title: string; rows: T[]; onChange: (r: T[]) => void; blank: T; cols: [keyof T & string, string, 'text' | 'number'][];
}) {
  return (
    <div>
      <h4 className="mb-1 font-semibold">{title}</h4>
      <table className="w-full max-w-3xl"><thead><tr>{cols.map(([, l]) => <th key={l} className="th">{l}</th>)}<th className="th" /></tr></thead>
        <tbody>{rows.map((r, i) => (
          <tr key={i}>{cols.map(([k, l, t]) => (
            <td key={k} className="td"><input aria-label={l} type={t} step="any" className={`input ${t === 'number' ? 'w-24 text-right' : ''}`} value={String(r[k])}
              onChange={(e) => onChange(rows.map((x, j) => (j === i ? { ...x, [k]: t === 'number' ? Number(e.target.value) : e.target.value } : x)))} /></td>
          ))}<td className="td"><button aria-label="Remove" onClick={() => onChange(rows.filter((_, j) => j !== i))} className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button></td></tr>
        ))}</tbody></table>
      <Button look="quiet" onClick={() => onChange([...rows, { ...blank }])}><Plus className="size-4" /> Add</Button>
    </div>
  );
}

function PublishDialog({ onClose }: { onClose: () => void }) {
  const [f, setF] = useState({ effectiveFrom: today(), note: '' });
  const save = useSave(() => api.post('/performance/policies/draft/publish', f), 'Rules published.', onClose);
  return (
    <FormDialog title="Publish the scoring rules" onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action="Publish">
      <p>New periods use the rules in force on their start date. Existing periods keep their rules.</p>
      <TextField label="In force from" type="date" required value={f.effectiveFrom} onChange={(e) => setF({ ...f, effectiveFrom: e.target.value })} />
      <AreaField label="Approval reference and note" required value={f.note} onChange={(e) => setF({ ...f, note: e.target.value })} />
    </FormDialog>
  );
}

// ---- periods and objectives -------------------------------------------------------------------------------------------

function Periods() {
  const list = usePeriods();
  const policies = usePolicies();
  const edit = useEdit();
  const [open, setOpen] = useState<Period | 'new' | null>(null);
  const [selected, setSelected] = useState<number | null>(null);
  const status = useSave(({ id, s }: { id: number; s: string }) => api.post(`/performance/periods/${id}/status`, { status: s }), 'Period updated.');
  if (list.isPending || policies.isPending) return <Loading />;
  if (list.isError || policies.isError) return <Empty>The periods could not be loaded.</Empty>;
  const version = new Map(policies.data.map((p) => [p.id, p.versionNo]));
  const current = list.data.find((p) => p.id === selected);
  return (
    <div className="space-y-4">
      {edit && <Button look="primary" onClick={() => setOpen('new')}><Plus className="size-4" /> Add a period</Button>}
      <div className="card overflow-x-auto">
        <table className="w-full">
          <thead><tr><th className="th">Code</th><th className="th">Period</th><th className="th">From</th><th className="th">To</th><th className="th">Rules</th><th className="th">Status</th><th className="th" /></tr></thead>
          <tbody>{list.data.map((p) => (
            <tr key={p.id} className={`hover:bg-canvas ${p.id === selected ? 'bg-navy-tint' : ''}`}>
              <td className="td font-semibold">{p.code}</td><td className="td">{p.name}</td><td className="td">{showDate(p.startDate)}</td><td className="td">{showDate(p.endDate)}</td>
              <td className="td">Version {version.get(p.policyVersionId)}</td>
              <td className="td"><Badge tone={p.status === 'OPEN' ? 'green' : p.status === 'CLOSED' ? 'grey' : 'blue'}>{words(p.status)}</Badge></td>
              <td className="td space-x-1 text-right whitespace-nowrap">
                <Button look="quiet" className="!py-0" onClick={() => setSelected(p.id)}>Objectives</Button>
                {edit && p.status !== 'CLOSED' && <Button look="quiet" className="!py-0" onClick={() => setOpen(p)}>Edit</Button>}
                {edit && p.status === 'PLANNING' && <Button look="quiet" className="!py-0" onClick={() => status.mutate({ id: p.id, s: 'OPEN' })}>Open</Button>}
                {edit && p.status === 'OPEN' && <Button look="quiet" className="!py-0" onClick={() => status.mutate({ id: p.id, s: 'CLOSED' })}>Close</Button>}
              </td>
            </tr>
          ))}</tbody>
        </table>
      </div>
      {current && <Objectives period={current} />}
      {open && <PeriodForm p={open === 'new' ? undefined : open} policies={policies.data.filter((x) => x.status === 'PUBLISHED')} onClose={() => setOpen(null)} />}
    </div>
  );
}

function PeriodForm({ p, policies, onClose }: { p?: Period; policies: PolicyVersion[]; onClose: () => void }) {
  const [f, setF] = useState({ code: p?.code ?? '', name: p?.name ?? '', startDate: p?.startDate ?? '', endDate: p?.endDate ?? '', policyVersionId: str(p?.policyVersionId) });
  const body = { ...f, policyVersionId: f.policyVersionId ? Number(f.policyVersionId) : null };
  const save = useSave(() => (p ? api.put('/performance/periods/' + p.id, body) : api.post('/performance/periods', body)), 'Period saved.', onClose);
  return (
    <FormDialog title={p ? `Edit ${p.name}` : 'New appraisal period'} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <TextField label="Code" required maxLength={30} disabled={!!p} hint="e.g. 2026" value={f.code} onChange={(e) => setF({ ...f, code: e.target.value })} />
      <TextField label="Name" required maxLength={160} hint="e.g. Annual appraisal 2026" value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} />
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="From" type="date" required value={f.startDate} onChange={(e) => setF({ ...f, startDate: e.target.value })} />
        <TextField label="To" type="date" required value={f.endDate} onChange={(e) => setF({ ...f, endDate: e.target.value })} />
      </div>
      <SelectField label="Scoring rules" value={f.policyVersionId} onChange={(e) => setF({ ...f, policyVersionId: e.target.value })}>
        <option value="">The version in force on the start date</option>
        {policies.map((x) => <option key={x.id} value={x.id}>Version {x.versionNo}, from {showDate(x.effectiveFrom)}</option>)}
      </SelectField>
    </FormDialog>
  );
}

function Objectives({ period }: { period: Period }) {
  const list = useQuery({ queryKey: ['perf', 'objectives', period.id], queryFn: () => api.get<Objective[]>(`/performance/periods/${period.id}/objectives`) });
  const snapshot = useSnapshot(today());
  const edit = useEdit() && period.status !== 'CLOSED';
  const [open, setOpen] = useState<Objective | 'new' | null>(null);
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>The objectives could not be loaded.</Empty>;
  const units = new Map((snapshot.data?.units ?? []).map((u) => [u.id, u.nameEn]));
  const institutional = list.data.filter((o) => o.unitId === null);
  return (
    <section className="card space-y-3 p-4">
      <div className="flex items-center justify-between"><h3 className="text-lg font-bold">Objectives for {period.name}</h3>
        {edit && <Button onClick={() => setOpen('new')}><Plus className="size-4" /> Add an objective</Button>}</div>
      {list.data.length === 0 ? <p className="text-ink-2">No objectives yet. Institutional objectives come first; divisional objectives support them, and goals link to either.</p> : (
        <ul className="space-y-2">{institutional.map((o) => (
          <li key={o.id}>
            <p><Badge tone="blue">Institutional</Badge> <b>{o.title}</b> {edit && <Button look="quiet" className="!py-0" onClick={() => setOpen(o)}>Edit</Button>}</p>
            {o.description && <p className="text-ink-2">{o.description}</p>}
            <ul className="mt-1 ml-6 space-y-1">{list.data.filter((c) => c.parentId === o.id).map((c) => (
              <li key={c.id}><Badge tone="gold">{units.get(c.unitId!) ?? 'Division'}</Badge> {c.title} {edit && <Button look="quiet" className="!py-0" onClick={() => setOpen(c)}>Edit</Button>}</li>
            ))}</ul>
          </li>
        ))}
          {list.data.filter((o) => o.unitId !== null && !list.data.some((p) => p.id === o.parentId)).map((c) => (
            <li key={c.id}><Badge tone="gold">{units.get(c.unitId!) ?? 'Division'}</Badge> {c.title} {edit && <Button look="quiet" className="!py-0" onClick={() => setOpen(c)}>Edit</Button>}</li>
          ))}
        </ul>
      )}
      {open && <ObjectiveForm period={period} o={open === 'new' ? undefined : open} institutional={institutional} units={snapshot.data?.units ?? []} onClose={() => setOpen(null)} />}
    </section>
  );
}

function ObjectiveForm({ period, o, institutional, units, onClose }: { period: Period; o?: Objective; institutional: Objective[]; units: { id: number; nameEn: string; active: boolean }[]; onClose: () => void }) {
  const [f, setF] = useState({ unitId: str(o?.unitId), parentId: str(o?.parentId), title: o?.title ?? '', description: o?.description ?? '', sortOrder: o?.sortOrder ?? 0 });
  const body = { ...f, unitId: f.unitId ? Number(f.unitId) : null, parentId: f.parentId ? Number(f.parentId) : null };
  const base = `/performance/periods/${period.id}/objectives`;
  const save = useSave(() => (o ? api.put(`${base}/${o.id}`, body) : api.post(base, body)), 'Objective saved.', onClose);
  return (
    <FormDialog title={o ? 'Edit objective' : 'New objective'} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <SelectField label="Level" value={f.unitId} onChange={(e) => setF({ ...f, unitId: e.target.value, parentId: e.target.value ? f.parentId : '' })}>
        <option value="">Institutional (whole Commission)</option>
        {units.filter((u) => u.active).map((u) => <option key={u.id} value={u.id}>{u.nameEn}</option>)}
      </SelectField>
      {f.unitId && <SelectField label="Supports the institutional objective" value={f.parentId} onChange={(e) => setF({ ...f, parentId: e.target.value })}>
        <option value="">–</option>{institutional.filter((x) => x.id !== o?.id).map((x) => <option key={x.id} value={x.id}>{x.title}</option>)}
      </SelectField>}
      <TextField label="Objective" required maxLength={300} value={f.title} onChange={(e) => setF({ ...f, title: e.target.value })} />
      <AreaField label="Description" value={f.description} onChange={(e) => setF({ ...f, description: e.target.value })} />
    </FormDialog>
  );
}

