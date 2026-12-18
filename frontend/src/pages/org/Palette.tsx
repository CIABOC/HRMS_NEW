import { FolderPlus, GripVertical, Plus, SquarePlus } from 'lucide-react';
import type { ReactNode } from 'react';
import type { Snapshot } from '../../api';
import { useI18n } from '../../i18n';
import { Button } from '../../ui';
import { Pill, type Drag } from './dnd';

/**
 * The things that can be dragged onto the chart: new units, new categories and the positions (designations).
 * Each part shows only to people who may use it; the server checks every change again.
 */
export function Palette({ view, data, canUnits, canCategories, canRequest, canAddPosition, onOpenPosition, onNewPosition, onNewUnit, onNewCategory }: {
  view: 'structure' | 'categories'; data: Snapshot;
  canUnits: boolean; canCategories: boolean; canRequest: boolean; canAddPosition: boolean;
  onOpenPosition: (id: number) => void; onNewPosition: () => void; onNewUnit: () => void; onNewCategory: () => void;
}) {
  const { t, nm } = useI18n();
  const used = new Set(data.posts.filter((p) => p.status === 'ACTIVE').map((p) => p.designationId));
  const positions = data.designations.filter((d) => d.active);
  // In the structure, a position is new until it has a post somewhere. In the categories, until it has a category.
  const isNew = (d: (typeof positions)[number]) => (view === 'structure' ? !used.has(d.id) : d.categoryId === null);
  const ordered = [...positions.filter(isNew), ...positions.filter((d) => !isNew(d))];
  const newCount = positions.filter(isNew).length;

  const showPositions = view === 'structure' ? canRequest : canCategories;
  const showNewThing = view === 'structure' ? canUnits : canCategories;
  if (!showPositions && !showNewThing && !canAddPosition) return null;

  const hint = view === 'structure'
    ? (canRequest ? 'Drag a position onto a unit to request approved posts there.' : '') + (canUnits ? ' Drag “New unit” onto a unit to create one inside it.' : '')
    : 'Drag a position onto a category to place it there.' + (canCategories ? ' Drag “New category” onto a category to create one inside it.' : '');

  return (
    <section aria-label="Drag onto the chart" className="border-b border-rule bg-gradient-to-r from-gold-tint to-white px-4 py-2.5 lg:px-6">
      <div className="mb-1.5 flex flex-wrap items-baseline gap-x-3">
        <h2 className="text-[13px] font-bold tracking-wide text-navy-deep uppercase">Drag onto the chart</h2>
        <p className="text-[12.5px] text-ink-2">{hint.trim()}</p>
        {showPositions && newCount > 0 && <p className="text-[12.5px] font-semibold text-gold-ink">{newCount} new {newCount === 1 ? 'position' : 'positions'} waiting to be placed</p>}
      </div>
      <div className="flex items-center gap-2 overflow-x-auto pb-1">
        {showNewThing && (view === 'structure'
          ? <Chip id="palette-new-unit" drag={{ kind: 'new-unit', label: t('New unit') }} onOpen={onNewUnit} strong icon={<SquarePlus className="size-3.5" />}>{t('New unit')}</Chip>
          : <Chip id="palette-new-category" drag={{ kind: 'new-category', label: t('New category') }} onOpen={onNewCategory} strong icon={<FolderPlus className="size-3.5" />}>{t('New category')}</Chip>)}
        {showNewThing && showPositions && <span className="h-6 w-px shrink-0 bg-rule" aria-hidden />}
        {showPositions && ordered.map((d) => (
          <Chip key={d.id} id={`palette-${view}-${d.id}`} onOpen={() => onOpenPosition(d.id)}
            drag={view === 'structure' ? { kind: 'request', designationId: d.id, label: nm(d) } : { kind: 'designation', id: d.id, categoryId: d.categoryId, label: nm(d) }}
            badge={isNew(d) ? 'New' : undefined}>{nm(d)}</Chip>
        ))}
        {canAddPosition && <Button look="quiet" className="shrink-0 !py-0.5" onClick={onNewPosition}><Plus className="size-4" /> New position</Button>}
      </div>
    </section>
  );
}

function Chip({ id, drag, onOpen, children, badge, strong, icon }: { id: string; drag: Drag; onOpen: () => void; children: ReactNode; badge?: string; strong?: boolean; icon?: ReactNode }) {
  return (
    <Pill id={id} drag={drag} enabled onOpen={onOpen}
      className={`flex shrink-0 items-center gap-1 rounded-full border py-0.5 pr-3 pl-1 text-[13px] whitespace-nowrap shadow-sm ${strong ? 'border-gold-bright bg-navy-deep font-semibold text-white' : 'border-gold-pill bg-white text-ink hover:bg-gold-tint'}`}>
      <GripVertical className={`size-3.5 ${strong ? 'text-gold-pill' : 'text-gold-bar'}`} aria-hidden />
      {icon}
      {children}
      {badge && <span className="ml-1 rounded-full bg-gold-bright px-1.5 text-[10.5px] font-bold tracking-wide text-navy-deep uppercase">{badge}</span>}
    </Pill>
  );
}
