import { ChevronDown, ChevronRight } from 'lucide-react';
import { useState, type ReactNode } from 'react';
import type { Coverage, Post, Snapshot, Unit } from '../../api';
import { useI18n } from '../../i18n';
import { byId, subtree } from '../../lib';
import { coverageLabel } from '../../ui';
import { DropZone, Pill, type Drop } from './dnd';

export interface ChartProps {
  data: Snapshot; canDrag: boolean; verdict: (d: Drop) => true | null | string | undefined;
  onUnit: (id: number) => void; onPost: (id: number) => void;
}

const dot: Record<Coverage, string> = {
  PERMANENT: 'bg-navy', ACTING: 'bg-amber-line', TEMPORARY: 'bg-amber-line', VACANT: 'border-2 border-red-ink bg-white',
  FROZEN: 'bg-[#a9b2c3]', ABOLISHED: 'bg-[#a9b2c3]',
};
export const changedRing = 'ring-2 ring-amber-line';

/** The units directly under a unit, in their chart order. */
export const childrenOf = (units: Unit[], id: number) =>
  units.filter((u) => u.parentId === id).sort((a, b) => a.sortOrder - b.sortOrder || a.id - b.id);

export function StructureChart(p: ChartProps) {
  const { nm } = useI18n();
  const root = p.data.units.find((u) => u.parentId === null);
  if (!root) return <p className="p-8 text-center text-ink-2">No organization structure is in force on this date.</p>;
  // The Commission, then each unit that is alone under the one above (the Director General), stacked down the middle.
  const spine = [root];
  for (let next = childrenOf(p.data.units, root.id); next.length === 1; next = childrenOf(p.data.units, next[0].id)) spine.push(next[0]);
  const top = spine[spine.length - 1];
  const children = childrenOf(p.data.units, top.id);
  return (
    <div className="chart">
      {spine.map((u, i) => (
        <div key={u.id} className="flex flex-col items-center">
          {i > 0 && <div className="chart-stem" />}
          <DropZone id={`u${u.id}`} drop={{ kind: 'unit', unit: u }} verdict={p.verdict} className="rounded-2xl p-1">
            {i === 0
              ? <button onClick={() => p.onUnit(u.id)} className={`max-w-96 rounded-full border-2 border-gold-bright bg-navy-deep px-7 py-2.5 text-center text-[15px] leading-snug font-bold text-white shadow-md ${u.change ? changedRing : ''}`}>{nm(u)}</button>
              : <Pill id={`unit${u.id}`} drag={{ kind: 'unit', id: u.id, label: nm(u) }} enabled={p.canDrag && u.active} onOpen={() => p.onUnit(u.id)}
                  className={`max-w-96 rounded-full border-2 border-gold-bar bg-navy px-6 py-2 text-center text-[14px] leading-snug font-bold text-white shadow ${u.change ? changedRing : ''}`}>{nm(u)}</Pill>}
            <div className="mx-auto w-56"><PostList {...p} unitId={u.id} /></div>
          </DropZone>
        </div>
      ))}
      {children.length > 0 && <div className="chart-stem" />}
      <div className="chart-row">
        {children.map((u) => (
          <div key={u.id} className="chart-col">
            <DropZone id={`u${u.id}`} drop={{ kind: 'unit', unit: u }} verdict={p.verdict} className="pb-2">
              <UnitPill {...p} unit={u} top />
              <UnitBody {...p} unit={u} />
            </DropZone>
          </div>
        ))}
      </div>
    </div>
  );
}

function UnitPill({ unit, data, canDrag, onUnit, top }: ChartProps & { unit: Unit; top?: boolean }) {
  const { nm } = useI18n();
  const inside = subtree(data.units, unit.id);
  const posts = data.posts.filter((x) => inside.has(x.unitId) && x.status === 'ACTIVE');
  const filled = posts.filter((x) => x.coverage === 'PERMANENT').length;
  return (
    <Pill id={`unit${unit.id}`} drag={{ kind: 'unit', id: unit.id, label: nm(unit) }} enabled={canDrag && unit.active} onOpen={() => onUnit(unit.id)}
      title={unit.change ? `${nm(unit)}: ${unit.change.toLowerCase()} in this draft` : undefined}
      className={`grid place-items-center rounded-[18px] px-3 text-center leading-tight font-bold text-ink ${top ? 'min-h-[62px] bg-gold-pill py-2' : 'bg-gold-pill/70 py-1.5'} ${unit.change ? changedRing : ''} ${unit.active ? '' : 'line-through opacity-60'}`}>
      <span>{nm(unit)}</span>
      {posts.length > 0 && <span className="text-[12px] font-semibold" aria-label={`${filled} of ${posts.length} posts filled`}>{filled} / {posts.length}</span>}
    </Pill>
  );
}

/** One connected list: sub-units first, then the positions of the unit itself. */
function UnitBody(p: ChartProps & { unit: Unit }) {
  return (
    <PostList {...p} unitId={p.unit.id}>
      {childrenOf(p.data.units, p.unit.id).map((u) => (
        <li key={'u' + u.id}>
          <DropZone id={`u${u.id}`} drop={{ kind: 'unit', unit: u }} verdict={p.verdict} className="rounded-2xl pb-1">
            <UnitPill {...p} unit={u} />
            <UnitBody {...p} unit={u} />
          </DropZone>
        </li>
      ))}
    </PostList>
  );
}

/** The positions placed directly in a unit, grouped by designation and grade. */
function PostList({ children = [], ...p }: ChartProps & { unitId: number; children?: ReactNode[] }) {
  const { nm } = useI18n();
  const designations = byId(p.data.designations);
  const groups = new Map<string, Post[]>();
  p.data.posts.filter((x) => x.unitId === p.unitId).forEach((x) => {
    const key = `${x.designationId}-${x.gradeId}`;
    groups.set(key, [...(groups.get(key) ?? []), x]);
  });
  if (groups.size === 0 && children.length === 0) return null;
  const order = new Map(p.data.designations.map((d, i) => [d.id, i]));
  return (
    <ul className="chart-list">
      {children}
      {[...groups.entries()].sort(([, a], [, b]) => order.get(a[0].designationId)! - order.get(b[0].designationId)!)
        .map(([key, posts]) => <li key={key}><PostGroup {...p} groupKey={key} posts={posts} name={nm(designations.get(posts[0].designationId))} /></li>)}
    </ul>
  );
}

function PostGroup({ posts, name, groupKey, unitId, canDrag, onPost }: ChartProps & { posts: Post[]; name: string; groupKey: string; unitId: number }) {
  const { t } = useI18n();
  const changed = posts.some((x) => x.change);
  const [toggled, setToggled] = useState<boolean | null>(null);
  const open = toggled ?? (changed && posts.length < 8);
  const active = posts.filter((x) => x.status === 'ACTIVE');
  const filled = active.filter((x) => x.coverage === 'PERMANENT').length;
  const Chevron = open ? ChevronDown : ChevronRight;
  return (
    <>
      <Pill id={`group${unitId}-${groupKey}`} drag={{ kind: 'posts', ids: active.map((x) => x.id), unitId, label: active.length === 1 ? name : `${active.length} × ${name}` }}
        enabled={canDrag && active.length > 0} onOpen={() => setToggled(!open)} expanded={open}
        className={`flex min-h-8 items-center gap-1 rounded-2xl bg-gold-soft py-1 pr-2.5 pl-1.5 text-[13px] leading-tight hover:bg-gold-hover ${changed ? changedRing : ''}`}>
        <Chevron className="size-3.5 shrink-0 text-gold-ink" aria-hidden />
        <span className="min-w-0 flex-1 break-words">{name}</span>
        <span className={`font-semibold ${filled < active.length ? 'text-red-ink' : 'text-gold-ink'}`} title={`${filled} of ${active.length} filled`}>{filled}/{active.length}</span>
      </Pill>
      {open && (
        <ul className="mt-1 space-y-1 pl-2">
          {posts.map((x) => (
            <li key={x.id}>
              <Pill id={`post${x.id}`} drag={{ kind: 'posts', ids: [x.id], unitId, label: `${x.postNo} ${name}` }} enabled={canDrag && x.status === 'ACTIVE'} onOpen={() => onPost(x.id)}
                className={`flex items-start gap-1.5 rounded-lg border border-gold-pill bg-white px-2 py-1 text-[12.5px] leading-snug hover:bg-gold-tint ${x.change ? changedRing : ''}`}>
                <span className={`mt-1 size-2.5 shrink-0 rounded-full ${dot[x.coverage]}`} aria-hidden />
                <span className="min-w-0"><b>{x.postNo}</b><br />
                  <span className="break-words text-ink-2">{x.holders.length ? x.holders.map((h) => h.name).join(', ') : t(coverageLabel[x.coverage])}</span></span>
              </Pill>
            </li>
          ))}
        </ul>
      )}
    </>
  );
}

export function Legend({ posts }: { posts: boolean }) {
  const { t } = useI18n();
  return (
    <ul className="flex flex-wrap gap-x-4 gap-y-1 text-[12.5px] text-ink-2" aria-label="Legend">
      {posts && (['PERMANENT', 'ACTING', 'VACANT', 'FROZEN'] as Coverage[]).map((c) => (
        <li key={c} className="flex items-center gap-1.5"><span className={`size-2.5 rounded-full ${dot[c]}`} />{c === 'ACTING' ? `${t('Acting')} / ${t('Temporary')}` : t(coverageLabel[c])}</li>
      ))}
      <li className="flex items-center gap-1.5"><span className={`h-2.5 w-4 rounded-full bg-gold-soft ${changedRing}`} />Changed in draft</li>
    </ul>
  );
}
