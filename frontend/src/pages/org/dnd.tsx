import { closestCenter, pointerWithin, rectIntersection, useDraggable, useDroppable, type CollisionDetection } from '@dnd-kit/core';
import type { KeyboardEvent, ReactNode } from 'react';
import type { Category, Ref, Snapshot, Unit } from '../../api';
import { subtree } from '../../lib';

/** What is being dragged. */
export type Drag =
  | { kind: 'unit'; id: number; label: string }
  | { kind: 'posts'; ids: number[]; unitId: number; label: string }
  | { kind: 'designation'; id: number; categoryId: number | null; label: string }
  | { kind: 'category'; id: number; label: string }
  | { kind: 'request'; designationId: number; label: string }
  /** From the palette: a unit or category that does not exist yet. Dropping it opens the form, already placed. */
  | { kind: 'new-unit'; label: string }
  | { kind: 'new-category'; label: string };

/** Where it can land. A category id of null is the "Uncategorized" tray. */
export type Drop = { kind: 'unit'; unit: Unit } | { kind: 'category'; category: Category | null };

/**
 * Checks a drop in the browser so the target can turn red before the mouse is released. The server repeats these checks
 * and many more. Returns null when nothing would change, a reason when it is not allowed, and true when it is fine.
 */
export function checkDrop(drag: Drag, drop: Drop, data: Snapshot, types: Map<number, Ref>): true | null | string {
  if (drop.kind === 'unit') {
    const target = drop.unit;
    if (!target.active) return `${target.nameEn} is being closed, so nothing can be placed in it.`;
    if (drag.kind === 'request' || drag.kind === 'new-unit') return true;
    if (drag.kind === 'posts') return drag.unitId === target.id ? null : true;
    if (drag.kind !== 'unit') return null;
    const unit = data.units.find((u) => u.id === drag.id)!;
    if (unit.id === target.id || unit.parentId === target.id) return null;
    if (subtree(data.units, unit.id).has(target.id)) return `${unit.nameEn} cannot be placed inside one of its own units, because that would make a circular hierarchy.`;
    const a = types.get(unit.typeId), b = types.get(target.typeId);
    if (a && b && !(b.rank! < a.rank! || (a.allowsNesting && a.id === b.id))) return `A ${a.nameEn} cannot be placed under a ${b.nameEn}.`;
    return true;
  }
  const target = drop.category;
  if (target?.closed) return `${target.nameEn} is closed, so nothing can be placed in it.`;
  if (drag.kind === 'new-category') return target ? true : null;
  if (drag.kind === 'designation') return drag.categoryId === (target?.id ?? null) ? null : true;
  if (drag.kind !== 'category' || drag.id === target?.id) return null;
  if (!target) return null;
  const category = data.categories.find((c) => c.id === drag.id)!;
  if (category.parentId === target.id) return null;
  return subtree(data.categories, category.id).has(target.id) ? `${category.nameEn} cannot be placed inside one of its own sub-categories.` : true;
}

/** Of all the targets under the pointer, the innermost one wins. */
export const innermost: CollisionDetection = (args) => {
  const hits = args.pointerCoordinates ? pointerWithin(args) : rectIntersection(args);
  if (hits.length === 0) return args.pointerCoordinates ? [] : closestCenter(args);
  const area = (id: string | number) => { const r = args.droppableRects.get(id); return r ? r.width * r.height : Infinity; };
  return [...hits].sort((a, b) => area(a.id) - area(b.id)).slice(0, 1);
};

export function DropZone({ id, drop, verdict, children, className = '' }: {
  id: string; drop: Drop; verdict: (d: Drop) => true | null | string | undefined; children: ReactNode; className?: string;
}) {
  const { setNodeRef, isOver } = useDroppable({ id, data: { drop } });
  const v = isOver ? verdict(drop) : undefined;
  return <div ref={setNodeRef} className={`${className} ${v === true ? 'drop-ok' : typeof v === 'string' ? 'drop-bad' : ''}`}>{children}</div>;
}

/** A pill that can be dragged (pointer, touch or Space), and opened with a click or Enter. */
export function Pill({ id, drag, enabled, onOpen, className = '', children, title, expanded }: {
  id: string; drag: Drag; enabled: boolean; onOpen: () => void; className?: string; children: ReactNode; title?: string; expanded?: boolean;
}) {
  const { setNodeRef, attributes, listeners, isDragging } = useDraggable({ id, data: { drag }, disabled: !enabled });
  return (
    <div ref={setNodeRef} {...attributes} {...listeners} aria-disabled={undefined} title={title} aria-expanded={expanded} onClick={onOpen}
      onKeyDown={(e: KeyboardEvent<HTMLDivElement>) => {
        if (e.key === 'Enter' && !isDragging && e.target === e.currentTarget) { e.preventDefault(); onOpen(); } else listeners?.onKeyDown?.(e);
      }}
      className={`select-none ${enabled ? 'cursor-grab touch-manipulation' : 'cursor-pointer'} ${isDragging ? 'opacity-35' : ''} ${className}`}>
      {children}
    </div>
  );
}
