import { useQuery } from '@tanstack/react-query';
import { ArrowDown, ArrowUp, Plus, Trash2 } from 'lucide-react';
import { useState } from 'react';
import { api, type ApproverType, type WorkflowOptions, type WorkflowProcessView, type WorkflowStepView, type WorkflowVersionView } from '../api';
import { showDate, showTime, today, useSave } from '../lib';
import { AreaField, Badge, Button, Empty, FormDialog, Loading, Page, TextField } from '../ui';

const approverLabel: Record<ApproverType, string> = {
  PERMISSION: 'Anyone with a permission', ROLE: 'Anyone with a role', DESIGNATION: 'The holder of a post (designation)', USER: 'A named user',
};
const operators = ['=', '!=', '<', '<=', '>', '>='];

/** Approval paths per process (SRS 3.22): edited as a draft, published from a date. Requests already under way keep their version. */
export default function WorkflowSetup() {
  const list = useQuery({ queryKey: ['workflow-processes'], queryFn: () => api.get<WorkflowProcessView[]>('/workflow/processes') });
  const [open, setOpen] = useState<number | null>(null);
  const startDraft = useSave((code: string) => api.post<{ id: number }>(`/workflow/processes/${code}/draft`), null, (r) => setOpen(r.id));
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>{list.error.message}</Empty>;
  return (
    <Page title="Approval workflows">
      <p className="text-ink-2">Each process has its own approval path. Stages run one after another; steps in the same stage run side by side and all must approve. A change is made in a draft and applies from the date it is published. Requests already waiting keep the version they started with.</p>
      <div className="grid gap-4 lg:grid-cols-2">
        {list.data.map((p) => {
          const current = p.versions.find((v) => v.inForce);
          const draft = p.versions.find((v) => v.status === 'DRAFT');
          const later = p.versions.filter((v) => v.status === 'PUBLISHED' && v.effectiveFrom && v.effectiveFrom > today());
          return (
            <section key={p.code} className="card space-y-3 p-4">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div><h2 className="text-lg font-bold text-navy-deep">{p.name}</h2><p className="text-[12.5px] text-ink-2">{p.category}</p></div>
                <Button look="primary" onClick={() => (draft ? setOpen(draft.id) : startDraft.mutate(p.code))}>{draft ? 'Continue draft' : 'Change the approval path'}</Button>
              </div>
              <ul className="space-y-1 text-[13px]">
                {current && <li><Badge tone="green">In force</Badge> <button className="link" onClick={() => setOpen(current.id)}>Version {current.versionNo}</button> from {showDate(current.effectiveFrom)}</li>}
                {later.map((v) => <li key={v.id}><Badge tone="blue">From {showDate(v.effectiveFrom)}</Badge> <button className="link" onClick={() => setOpen(v.id)}>Version {v.versionNo}</button></li>)}
                {draft && <li><Badge tone="gold">Draft</Badge> <button className="link" onClick={() => setOpen(draft.id)}>Version {draft.versionNo}</button>, started by {draft.createdBy}</li>}
                {p.versions.filter((v) => v.status === 'PUBLISHED' && !v.inForce && !later.includes(v)).length > 0 &&
                  <li className="text-ink-2">Earlier versions: {p.versions.filter((v) => v.status === 'PUBLISHED' && !v.inForce && !later.includes(v)).map((v) => (
                    <button key={v.id} className="link mr-2" onClick={() => setOpen(v.id)}>{v.versionNo}</button>))}</li>}
              </ul>
            </section>
          );
        })}
      </div>
      {open !== null && <VersionDialog id={open} process={list.data.find((p) => p.versions.some((v) => v.id === open))} onClose={() => setOpen(null)} />}
    </Page>
  );
}

function VersionDialog({ id, process, onClose }: { id: number; process?: WorkflowProcessView; onClose: () => void }) {
  const version = useQuery({ queryKey: ['workflow-version', id], queryFn: () => api.get<WorkflowVersionView>(`/workflow/versions/${id}`) });
  const options = useQuery({ queryKey: ['workflow-options'], queryFn: () => api.get<WorkflowOptions>('/workflow/options') });
  if (!version.data || !options.data || !process) return <FormDialog title="Approval path" onClose={onClose} onSubmit={onClose} wide><Loading /></FormDialog>;
  return version.data.version.status === 'DRAFT'
    ? <DraftEditor key={version.data.version.id} view={version.data} process={process} options={options.data} onClose={onClose} />
    : <PublishedView view={version.data} process={process} onClose={onClose} />;
}

function PublishedView({ view, process, onClose }: { view: WorkflowVersionView; process: WorkflowProcessView; onClose: () => void }) {
  const v = view.version;
  return (
    <FormDialog title={`${process.name}: version ${v.versionNo}`} onClose={onClose} onSubmit={onClose} action="Close" wide>
      <p className="text-ink-2">Published by {v.publishedBy}, {showTime(v.publishedAt)}; in force from {showDate(v.effectiveFrom)}. Published versions cannot be changed: start a draft to make a new one.{v.note && <> Note: {v.note}</>}</p>
      <ol className="space-y-2">
        {view.steps.map((s) => (
          <li key={s.id} className="rounded-lg border border-rule px-3 py-2"><b>Stage {s.stageNo}: {s.name}</b><p className="text-[13px] text-ink-2">{s.description}</p></li>
        ))}
      </ol>
    </FormDialog>
  );
}

const blank = (stageNo: number): WorkflowStepView => ({ stageNo, name: '', approverType: 'PERMISSION', approverValue: '', unitRule: 'ANY', conditionAttr: null, conditionOp: null, conditionValue: null });

function DraftEditor({ view, process, options, onClose }: { view: WorkflowVersionView; process: WorkflowProcessView; options: WorkflowOptions; onClose: () => void }) {
  const [steps, setSteps] = useState<WorkflowStepView[]>(view.steps.map((s) => ({ ...s })));
  const [publishing, setPublishing] = useState(false);
  const save = useSave(() => api.put<WorkflowVersionView>(`/workflow/versions/${view.version.id}/steps`, steps), 'Draft saved.');
  const discard = useSave(() => api.del(`/workflow/versions/${view.version.id}`), 'Draft discarded.', onClose);
  const set = (i: number, patch: Partial<WorkflowStepView>) => setSteps(steps.map((s, j) => (j === i ? { ...s, ...patch } : s)));
  const move = (i: number, by: number) => {
    const next = [...steps];
    [next[i], next[i + by]] = [next[i + by], next[i]];
    setSteps(next);
  };
  const choices = (t: ApproverType) => (t === 'PERMISSION' ? options.permissions : t === 'ROLE' ? options.roles : t === 'DESIGNATION' ? options.designations : options.users);
  const maxStage = Math.max(0, ...steps.map((s) => s.stageNo));
  // The publish dialog sits beside the editor, not inside its form, so that submitting one does not submit the other.
  return (<>
    <FormDialog title={`${process.name}: draft version ${view.version.versionNo}`} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action="Save draft" wide>
      <p className="text-ink-2">Give steps the same stage number to have them approved side by side. A condition makes a step apply only to some requests; a stage whose steps all do not apply is skipped.</p>
      {process.attributes.length > 0 && <p className="text-[12.5px] text-ink-2">Facts this process provides for conditions: {process.attributes.map((a) => `${a.name} (${a.description})`).join('; ')}.</p>}
      <ol className="space-y-3">
        {steps.map((s, i) => (
          <li key={i} className="space-y-2 rounded-lg border border-rule p-3">
            <div className="flex flex-wrap items-end gap-2">
              <TextField label="Stage" type="number" min={1} max={50} required wrap="w-20" value={s.stageNo} onChange={(e) => set(i, { stageNo: Number(e.target.value) })} />
              <TextField label="Step name" required maxLength={160} wrap="min-w-56 flex-1" placeholder="For example: Director's recommendation" value={s.name} onChange={(e) => set(i, { name: e.target.value })} />
              <div className="flex gap-1 pb-1">
                <button type="button" aria-label="Move up" disabled={i === 0} onClick={() => move(i, -1)} className="rounded p-1 hover:bg-canvas disabled:opacity-30"><ArrowUp className="size-4" /></button>
                <button type="button" aria-label="Move down" disabled={i === steps.length - 1} onClick={() => move(i, 1)} className="rounded p-1 hover:bg-canvas disabled:opacity-30"><ArrowDown className="size-4" /></button>
                <button type="button" aria-label="Remove step" onClick={() => setSteps(steps.filter((_, j) => j !== i))} className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button>
              </div>
            </div>
            <div className="grid gap-2 sm:grid-cols-2">
              <label className="space-y-1"><span className="block font-semibold">Who approves</span>
                <select className="input" value={s.approverType} onChange={(e) => set(i, { approverType: e.target.value as ApproverType, approverValue: '' })}>
                  {(Object.keys(approverLabel) as ApproverType[]).map((t) => <option key={t} value={t}>{approverLabel[t]}</option>)}
                </select>
              </label>
              <label className="space-y-1"><span className="block font-semibold">Which</span>
                <select className="input" required value={s.approverValue} onChange={(e) => set(i, { approverValue: e.target.value })}>
                  <option value="">Choose</option>
                  {choices(s.approverType).map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
                </select>
              </label>
            </div>
            <label className="flex items-center gap-2"><input type="checkbox" checked={s.unitRule === 'SUBJECT_UNIT'} onChange={(e) => set(i, { unitRule: e.target.checked ? 'SUBJECT_UNIT' : 'ANY' })} />
              Only approvers responsible for the unit the request concerns (by the unit of their role, or by holding a post in that unit or above it)</label>
            <div className="flex flex-wrap items-end gap-2">
              <label className="space-y-1"><span className="block font-semibold">Applies</span>
                <select className="input !w-auto" value={s.conditionAttr ?? ''} onChange={(e) => set(i, e.target.value ? { conditionAttr: e.target.value, conditionOp: s.conditionOp ?? '=' } : { conditionAttr: null, conditionOp: null, conditionValue: null })}>
                  <option value="">Always</option>
                  {process.attributes.map((a) => <option key={a.name} value={a.name}>Only when {a.description.toLowerCase()}</option>)}
                </select>
              </label>
              {s.conditionAttr && <>
                <select aria-label="Comparison" className="input !w-auto" value={s.conditionOp ?? '='} onChange={(e) => set(i, { conditionOp: e.target.value })}>{operators.map((o) => <option key={o} value={o}>{o}</option>)}</select>
                <input aria-label="Value" className="input !w-32" required value={s.conditionValue ?? ''} onChange={(e) => set(i, { conditionValue: e.target.value })} />
              </>}
            </div>
          </li>
        ))}
      </ol>
      <div className="flex flex-wrap gap-2">
        <Button onClick={() => setSteps([...steps, blank(maxStage + 1)])}><Plus className="size-4" /> Add a stage</Button>
        {maxStage > 0 && <Button onClick={() => setSteps([...steps, blank(maxStage)])}><Plus className="size-4" /> Add a step to stage {maxStage}</Button>}
        <span className="flex-1" />
        <Button look="danger" onClick={() => window.confirm('Discard this draft?') && discard.mutate(undefined)}>Discard draft</Button>
        <Button look="primary" onClick={() => setPublishing(true)}>Publish…</Button>
      </div>
    </FormDialog>
    {publishing && <PublishDialog id={view.version.id} steps={steps} onClose={() => setPublishing(false)} onDone={onClose} />}
  </>);
}

function PublishDialog({ id, steps, onClose, onDone }: { id: number; steps: WorkflowStepView[]; onClose: () => void; onDone: () => void }) {
  const [f, setF] = useState({ effectiveFrom: today(), note: '' });
  const publish = useSave(async () => {
    await api.put(`/workflow/versions/${id}/steps`, steps);
    return api.post(`/workflow/versions/${id}/publish`, f);
  }, 'Workflow published.', onDone);
  return (
    <FormDialog title="Publish the approval path" onClose={onClose} onSubmit={() => publish.mutate(undefined)} busy={publish.isPending} action="Publish">
      <p className="text-ink-2">Requests submitted from this date follow the new path. Requests already waiting keep the path they started with. A published version cannot be changed.</p>
      <TextField label="In force from" type="date" required min={today()} value={f.effectiveFrom} onChange={(e) => setF({ ...f, effectiveFrom: e.target.value })} />
      <AreaField label="Note" maxLength={2000} placeholder="For example: the authority's decision that approved this path" value={f.note} onChange={(e) => setF({ ...f, note: e.target.value })} />
    </FormDialog>
  );
}
