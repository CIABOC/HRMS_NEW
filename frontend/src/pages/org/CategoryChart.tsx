import { Lock } from 'lucide-react';
import type { ReactNode } from 'react';
import type { Category, Snapshot } from '../../api';
import { useI18n } from '../../i18n';
import { DropZone, Pill, type Drop } from './dnd';
import { changedRing } from './StructureChart';

interface Props {
  data: Snapshot; canDrag: boolean; verdict: (d: Drop) => true | null | string | undefined;
  onCategory: (id: number) => void; onDesignation: (id: number) => void;
}

export function CategoryChart(p: Props) {
  const { t } = useI18n();
  const top = p.data.categories.filter((c) => c.parentId === null);
  return (
    <div className="chart">
      <p className="rounded-full border-2 border-gold-bright bg-navy-deep px-7 py-2.5 text-[15px] font-bold text-white shadow-md">{t('Position categories')}</p>
      <div className="chart-stem" />
      <div className="chart-row">
        {top.map((c) => (
          <div key={c.id} className="chart-col">
            <CategoryNode {...p} category={c} top />
          </div>
        ))}
        <div className="chart-col">
          <DropZone id="c-none" drop={{ kind: 'category', category: null }} verdict={p.verdict} className="rounded-[18px] pb-2">
            <p className="grid min-h-[62px] place-items-center rounded-[18px] border-2 border-dashed border-gold-pill bg-white px-3 text-center font-bold text-ink-2">{t('Uncategorized')}</p>
            <DesignationList {...p} categoryId={null} />
          </DropZone>
        </div>
      </div>
    </div>
  );
}

function CategoryNode({ category, top, ...p }: Props & { category: Category; top?: boolean }) {
  const { nm } = useI18n();
  const children = p.data.categories.filter((c) => c.parentId === category.id);
  return (
    <DropZone id={`c${category.id}`} drop={{ kind: 'category', category }} verdict={p.verdict} className="rounded-[18px] pb-2">
      <Pill id={`category${category.id}`} drag={{ kind: 'category', id: category.id, label: nm(category) }} enabled={p.canDrag && !category.closed} onOpen={() => p.onCategory(category.id)}
        className={`flex items-center justify-center gap-1.5 rounded-[18px] px-3 text-center leading-tight font-bold ${top ? 'min-h-[62px] bg-gold-pill py-2' : 'bg-gold-pill/70 py-1.5'} ${category.changed ? changedRing : ''} ${category.closed ? 'opacity-60' : ''}`}>
        {category.closed && <Lock className="size-3.5 shrink-0" aria-label="Closed" />}{nm(category)}
      </Pill>
      <DesignationList {...p} categoryId={category.id}>{children.map((c) => <li key={'c' + c.id}><CategoryNode {...p} category={c} /></li>)}</DesignationList>
    </DropZone>
  );
}

function DesignationList({ data, canDrag, onDesignation, categoryId, children = [] }: Props & { categoryId: number | null; children?: ReactNode[] }) {
  const { nm } = useI18n();
  const known = new Set(data.categories.map((c) => c.id));
  const list = data.designations.filter((d) => (d.categoryId !== null && known.has(d.categoryId) ? d.categoryId : null) === categoryId
    && (d.active || data.posts.some((p) => p.designationId === d.id)));
  if (list.length === 0 && children.length === 0) return null;
  return (
    <ul className="chart-list">
      {children}
      {list.map((d) => {
        const posts = data.posts.filter((p) => p.designationId === d.id && p.status === 'ACTIVE').length;
        return (
          <li key={d.id}>
            <Pill id={`designation${d.id}`} drag={{ kind: 'designation', id: d.id, categoryId: d.categoryId, label: nm(d) }} enabled={canDrag} onOpen={() => onDesignation(d.id)}
              className={`flex min-h-8 items-center gap-2 rounded-2xl bg-gold-soft px-3 py-1 text-[13px] leading-tight hover:bg-gold-hover ${d.changed ? changedRing : ''}`}>
              <span className="min-w-0 flex-1 break-words">{nm(d)}</span>
              <span className="font-semibold text-gold-ink" title={`${posts} approved posts`}>{posts}</span>
            </Pill>
          </li>
        );
      })}
    </ul>
  );
}
