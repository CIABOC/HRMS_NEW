import { DndContext, DragOverlay, KeyboardSensor, MouseSensor, TouchSensor, useSensor, useSensors, type DragEndEvent } from '@dnd-kit/core';
import { useQuery } from '@tanstack/react-query';
import { Maximize2, Minus, Plus } from 'lucide-react';
import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { api, ApiError, type ChangeSet, type ChangeSetSummary, type ItemInput } from '../../api';
import { PostDrawer } from '../../components/PostDrawer';
import { useI18n } from '../../i18n';
import { byId, showDate, today, useCan, useRefs, useSave, useSnapshot } from '../../lib';
import { Button, DateInput, Loading, Tabs, useToast } from '../../ui';
import { CategoryChart } from './CategoryChart';
import { RefForm } from '../Reference';
import { checkDrop, innermost, type Drag, type Drop } from './dnd';
import { DraftBar } from './DraftBar';
import { CategoryDialog, DesignationDrawer, UnitDialog, UnitDrawer } from './drawers';
import { Palette } from './Palette';
import { Legend, StructureChart } from './StructureChart';

type Open = { kind: 'unit' | 'post' | 'designation' | 'category'; id: number } | { kind: 'new-unit'; parentId: number | null } | { kind: 'new-category'; parentId: number | null } | { kind: 'new-position' } | null;

export default function OrgChartPage() {
  const { t } = useI18n();
  const can = useCan();
  const toast = useToast();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const view = params.get('view') === 'categories' ? 'categories' : 'structure';
  const draftId = params.get('draft') ? Number(params.get('draft')) : null;
  const asOf = params.get('date') || today();
  const set = (changes: Record<string, string | null>) => setParams((old) => {
    const next = new URLSearchParams(old);
    Object.entries(changes).forEach(([k, v]) => (v === null ? next.delete(k) : next.set(k, v)));
    return next;
  }, { replace: true });

  const snapshot = useSnapshot(draftId ? null : asOf, draftId);
  const draft = useQuery({ queryKey: ['change-set', draftId], queryFn: () => api.get<ChangeSet>('/org/change-sets/' + draftId), enabled: draftId !== null });
  const sets = useQuery({ queryKey: ['change-sets'], queryFn: () => api.get<ChangeSetSummary[]>('/org/change-sets') });
  const types = byId(useRefs('unit-types').data);

  const editable = can('ORG_EDIT') && (draftId ? draft.data?.status === 'DRAFT' || draft.data?.status === 'RETURNED' : asOf === today());
  const [dragging, setDragging] = useState<Drag | null>(null);
  const [open, setOpen] = useState<Open>(null);

  /** Adds changes to the open draft, or starts a draft with them. Nothing official changes here. */
  const propose = useSave(async (items: ItemInput[]) => {
    if (draftId) return api.post<ChangeSet>(`/org/change-sets/${draftId}/items`, items);
    const created = await api.post<ChangeSet>('/org/change-sets', {});
    try {
      return await api.post<ChangeSet>(`/org/change-sets/${created.id}/items`, items);
    } catch (e) {
      await api.del('/org/change-sets/' + created.id).catch(() => undefined); // do not leave an empty draft behind
      throw e;
    }
  }, null, (result) => { if (!draftId) set({ draft: String(result.id), date: null }); });

  const sensors = useSensors(
    useSensor(MouseSensor, { activationConstraint: { distance: 6 } }),
    useSensor(TouchSensor, { activationConstraint: { delay: 220, tolerance: 8 } }),
    useSensor(KeyboardSensor, { keyboardCodes: { start: ['Space'], cancel: ['Escape'], end: ['Space', 'Enter'] } }),
  );
  const data = snapshot.data;
  const verdict = useCallback((drop: Drop) => (dragging && data ? checkDrop(dragging, drop, data, types) : undefined), [dragging, data, types]);

  function dropped(e: DragEndEvent) {
    setDragging(null);
    const drag = e.active.data.current?.drag as Drag | undefined;
    const drop = e.over?.data.current?.drop as Drop | undefined;
    if (!drag || !drop || !data) return;
    const result = checkDrop(drag, drop, data, types);
    if (result === null) return;
    if (typeof result === 'string') return toast.error([result]);
    if (drop.kind === 'unit') {
      if (drag.kind === 'request') return navigate(`/cadre/requests/new?designation=${drag.designationId}&unit=${drop.unit.id}`);
      if (drag.kind === 'new-unit') return setOpen({ kind: 'new-unit', parentId: drop.unit.id });
      if (drag.kind === 'unit') propose.mutate([{ type: 'MOVE_UNIT', targetId: drag.id, toId: drop.unit.id }]);
      if (drag.kind === 'posts') propose.mutate(drag.ids.map((targetId) => ({ type: 'MOVE_POST', targetId, toId: drop.unit.id })));
    } else {
      const toId = drop.category?.id ?? null;
      if (drag.kind === 'new-category') return setOpen({ kind: 'new-category', parentId: toId });
      if (drag.kind === 'designation') propose.mutate([{ type: 'CATEGORIZE_DESIGNATION', targetId: drag.id, toId }]);
      if (drag.kind === 'category') propose.mutate([{ type: 'MOVE_CATEGORY', targetId: drag.id, toId }]);
    }
  }

  // ---- zoom -----------------------------------------------------------------------------------------------------
  const [zoom, setZoom] = useState(1);
  const frame = useRef<HTMLDivElement>(null);
  const canvas = useRef<HTMLDivElement>(null);
  const fit = () => {
    if (!frame.current || !canvas.current) return;
    const natural = canvas.current.getBoundingClientRect().width / zoom;
    setZoom(Math.max(0.4, Math.min(1, Math.floor((frame.current.clientWidth / natural) * 100) / 100)));
  };
  // Start centred on the top of the chart, as it is wider than most screens.
  const ready = !!data;
  useEffect(() => {
    const f = frame.current;
    if (f) f.scrollLeft = (f.scrollWidth - f.clientWidth) / 2;
  }, [ready, view]);

  const openDrafts = (sets.data ?? []).filter((s) => s.status === 'DRAFT' || s.status === 'RETURNED');
  const missing = draft.isError && draft.error instanceof ApiError ? draft.error.message : null;

  return (
    <DndContext sensors={sensors} collisionDetection={innermost} onDragStart={(e) => setDragging(e.active.data.current?.drag ?? null)} onDragCancel={() => setDragging(null)} onDragEnd={dropped}
      accessibility={{ screenReaderInstructions: { draggable: 'Press Space to pick up, arrow keys to move, Space to drop, Escape to cancel. Press Enter for details, where you can also move it using a list.' } }}>
      <div className="flex h-[calc(100dvh-49px)] flex-col lg:h-dvh">
        <div className="space-y-3 border-b border-rule bg-white px-4 pt-4 lg:px-6">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h1 className="text-2xl font-bold tracking-tight">{t('Organization chart')}</h1>
            <div className="flex flex-wrap items-center gap-2">
              {!draftId && (
                <label className="flex items-center gap-2 font-semibold">{t('As of')}
                  <DateInput className="input !w-auto !py-1.5" value={asOf} onChange={(e) => e.target.value && set({ date: e.target.value === today() ? null : e.target.value })} />
                </label>
              )}
              {!draftId && can('ORG_EDIT') && openDrafts.length > 0 && (
                <select aria-label="Open a draft" className="input !w-auto !py-1.5" value="" onChange={(e) => set({ draft: e.target.value, date: null })}>
                  <option value="" disabled>Open a draft ({openDrafts.length})</option>
                  {openDrafts.map((s) => <option key={s.id} value={s.id}>{s.changeNo} · {s.title}</option>)}
                </select>
              )}
              {editable && view === 'structure' && <Button look={draftId ? 'plain' : 'primary'} onClick={() => setOpen({ kind: 'new-unit', parentId: null })}><Plus className="size-4" /> {t('New unit')}</Button>}
              {can('ORG_EDIT') && view === 'categories' && <Button look={draftId ? 'plain' : 'primary'} onClick={() => setOpen({ kind: 'new-category', parentId: null })}><Plus className="size-4" /> {t('New category')}</Button>}
            </div>
          </div>
          <div className="flex flex-wrap items-end justify-between gap-x-4">
            <Tabs tabs={[['structure', t('Organization structure')], ['categories', t('Position categories')]]} value={view} onChange={(v) => set({ view: v === 'structure' ? null : v })} />
            <div className="flex items-center gap-4 pb-2">
              <Legend posts={view === 'structure'} />
              <div className="flex items-center gap-0.5" role="group" aria-label="Zoom">
                <Button look="quiet" className="!px-1.5" aria-label="Zoom out" onClick={() => setZoom((z) => Math.max(0.4, Math.round(z * 10 - 1) / 10))}><Minus className="size-4" /></Button>
                <button className="w-11 text-center font-semibold" aria-label="Reset zoom" onClick={() => setZoom(1)}>{Math.round(zoom * 100)}%</button>
                <Button look="quiet" className="!px-1.5" aria-label="Zoom in" onClick={() => setZoom((z) => Math.min(1.5, Math.round(z * 10 + 1) / 10))}><Plus className="size-4" /></Button>
                <Button look="quiet" className="!px-1.5" aria-label="Fit to width" onClick={fit}><Maximize2 className="size-4" /></Button>
              </div>
            </div>
          </div>
        </div>

        {missing && <p role="alert" className="bg-red-tint px-6 py-3 text-red-ink">{missing} <button className="link" onClick={() => set({ draft: null })}>Show the official chart</button></p>}
        {draft.data && <DraftBar key={draft.data.id + draft.data.status} draft={draft.data} onClose={() => set({ draft: null })} />}
        {!draftId && asOf !== today() && <p className="bg-navy-tint px-6 py-2 text-navy-deep">The structure as it {asOf < today() ? 'was' : 'will be'} on {showDate(asOf)}. <button className="link" onClick={() => set({ date: null })}>Show today to make changes</button></p>}
        {data && (
          <Palette view={view} data={data}
            canUnits={editable} canCategories={editable} canRequest={!draftId && editable && can('CADRE_EDIT')} canAddPosition={can('MASTER_EDIT')}
            onOpenPosition={(id) => (view === 'structure' ? navigate(`/cadre/requests/new?designation=${id}`) : setOpen({ kind: 'designation', id }))}
            onNewPosition={() => setOpen({ kind: 'new-position' })}
            onNewUnit={() => setOpen({ kind: 'new-unit', parentId: null })} onNewCategory={() => setOpen({ kind: 'new-category', parentId: null })} />
        )}

        <div ref={frame} className="min-h-0 flex-1 overflow-auto" aria-busy={snapshot.isFetching || propose.isPending}>
          {!data ? (snapshot.isError ? <p role="alert" className="p-8 text-center text-red-ink">{snapshot.error.message}</p> : <Loading />) : (
            <div ref={canvas} style={{ zoom }} className="inline-block min-w-full">
              {view === 'structure'
                ? <StructureChart data={data} canDrag={editable} verdict={verdict} onUnit={(id) => setOpen({ kind: 'unit', id })} onPost={(id) => setOpen({ kind: 'post', id })} />
                : <CategoryChart data={data} canDrag={editable} verdict={verdict} onCategory={(id) => setOpen({ kind: 'category', id })} onDesignation={(id) => setOpen({ kind: 'designation', id })} />}
            </div>
          )}
        </div>
      </div>

      <DragOverlay dropAnimation={null}>
        {dragging && <div className="w-max max-w-60 cursor-grabbing rounded-2xl border border-gold-bright bg-navy-deep px-3.5 py-1.5 font-semibold text-white shadow-xl">{dragging.label}</div>}
      </DragOverlay>

      {data && open?.kind === 'unit' && <UnitDrawer id={open.id} data={data} editable={editable} onClose={() => setOpen(null)} onPropose={propose.mutate} onAdd={() => setOpen({ kind: 'new-unit', parentId: open.id })} />}
      {data && open?.kind === 'new-unit' && <UnitDialog data={data} parentId={open.parentId} onClose={() => setOpen(null)} onSave={(unit) => propose.mutate([{ type: 'CREATE_UNIT', unit }], { onSuccess: () => setOpen(null) })} busy={propose.isPending} />}
      {data && open?.kind === 'post' && <PostDrawer id={open.id} data={data} inDraft={draftId !== null} onClose={() => setOpen(null)} onPropose={editable ? propose.mutate : undefined} />}
      {data && open?.kind === 'designation' && <DesignationDrawer id={open.id} data={data} editable={editable} onClose={() => setOpen(null)} onPropose={propose.mutate} />}
      {data && (open?.kind === 'category' || open?.kind === 'new-category') && <CategoryDialog category={open.kind === 'category' ? data.categories.find((c) => c.id === open.id) : undefined} parentId={open.kind === 'new-category' ? open.parentId : null} data={data} editable={editable} onPropose={propose.mutate} onClose={() => setOpen(null)} />}
      {open?.kind === 'new-position' && <RefForm kind="designations" next={(data?.designations.length ?? 0) + 1} onClose={() => setOpen(null)} />}
    </DndContext>
  );
}
