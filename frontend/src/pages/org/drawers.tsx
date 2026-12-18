import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, type Category, type ItemInput, type Snapshot, type UnitData } from '../../api';
import { useI18n } from '../../i18n';
import { byId, showDate, subtree, today, useRefs, useSave, words } from '../../lib';
import { Badge, Button, CheckField, Dialog, Facts, FormDialog, SelectField, TextField } from '../../ui';

type Propose = (items: ItemInput[], options?: { onSuccess?: () => void }) => void;

export const period = (from: string, lastDay: string | null, replaced: boolean) =>
  replaced ? `${showDate(from)} (replaced the same day)` : lastDay ? `${showDate(from)} to ${showDate(lastDay)}` : `since ${showDate(from)}`;

/** A list to move something with, for people who do not drag. */
export function MoveTo({ label, value, options, onMove, none }: { label: string; value: number | null; options: { id: number; label: string }[]; onMove: (id: number | null) => void; none?: string }) {
  const [to, setTo] = useState(String(value ?? ''));
  return (
    <div className="flex items-end gap-2">
      <SelectField label={label} wrap="flex-1 min-w-0" value={to} onChange={(e) => setTo(e.target.value)}>
        {none !== undefined && <option value="">{none}</option>}
        {options.map((o) => <option key={o.id} value={o.id}>{o.label}</option>)}
      </SelectField>
      <Button disabled={to === String(value ?? '')} onClick={() => onMove(to ? Number(to) : null)}>Add to draft</Button>
    </div>
  );
}

export function UnitDrawer({ id, data, editable, onClose, onPropose, onAdd }: { id: number; data: Snapshot; editable: boolean; onClose: () => void; onPropose: Propose; onAdd: () => void }) {
  const { t, nm } = useI18n();
  const types = byId(useRefs('unit-types').data), locations = byId(useRefs('locations').data), centres = byId(useRefs('cost-centres').data);
  const units = byId(data.units);
  const unit = units.get(id);
  const [editing, setEditing] = useState(false);
  const history = useQuery({
    queryKey: ['unit-history', id],
    queryFn: () => api.get<{ from: string; lastDay: string | null; replacedSameDay: boolean; nameEn: string; parentId: number | null; status: string; changeNo: string | null; recordedBy: string }[]>(`/org/units/${id}/history`),
  });
  if (!unit) return null;
  const inside = subtree(data.units, id);
  const posts = data.posts.filter((p) => inside.has(p.unitId) && p.status === 'ACTIVE');
  const count = (c: string) => posts.filter((p) => p.coverage === c).length;
  if (editing) {
    return <UnitDialog data={data} unit={{ ...unit }} onClose={() => setEditing(false)} onSave={(u) => onPropose([{ type: 'UPDATE_UNIT', targetId: id, unit: u }], { onSuccess: onClose })} />;
  }
  return (
    <Dialog side title={nm(unit)} onClose={onClose}>
      <div className="space-y-6">
        {unit.change && <Badge tone="amber">{words(unit.change)} in this draft</Badge>}
        <Facts rows={[
          [t('Code'), unit.code], ['Type', nm(types.get(unit.typeId))], ['Belongs to', nm(units.get(unit.parentId ?? -1))],
          [t('Location'), nm(locations.get(unit.locationId ?? -1))], [t('Cost centre'), nm(centres.get(unit.costCentreId ?? -1))],
          ['Posts', `${posts.length} approved and active: ${count('PERMANENT')} filled, ${count('ACTING') + count('TEMPORARY')} covered, ${count('VACANT')} vacant`],
        ]} />
        <Link className="link block" to={`/posts?unit=${id}`}>List the posts in this unit</Link>
        {editable && unit.active && (
          <div className="space-y-3 rounded-xl bg-canvas p-4">
            <div className="flex flex-wrap gap-2">
              <Button onClick={() => setEditing(true)}>{t('Edit')}</Button>
              <Button onClick={onAdd}>Add a unit inside</Button>
              {unit.parentId !== null && <Button look="danger" onClick={() => onPropose([{ type: 'CLOSE_UNIT', targetId: id }], { onSuccess: onClose })}>Close this unit</Button>}
            </div>
            {unit.parentId !== null && <MoveTo label="Move under" value={unit.parentId} options={data.units.filter((u) => u.active && !inside.has(u.id)).map((u) => ({ id: u.id, label: nm(u) }))}
              onMove={(to) => onPropose([{ type: 'MOVE_UNIT', targetId: id, toId: to }], { onSuccess: onClose })} />}
          </div>
        )}
        <div>
          <h3 className="mb-2 font-bold">{t('History')}</h3>
          <ol className="space-y-2">
            {history.data?.map((h, i) => (
              <li key={i} className={`border-l-2 border-gold-pill pl-3 ${h.replacedSameDay ? 'text-ink-2' : ''}`}>
                <p className="font-semibold">{h.nameEn}{h.status === 'CLOSED' && ' (closed)'}</p>
                <p className="text-ink-2">{period(h.from, h.lastDay, h.replacedSameDay)}{h.parentId && `, under ${nm(units.get(h.parentId)) || 'a unit no longer shown'}`}. {h.changeNo ?? 'Initial record'}, {h.recordedBy}</p>
              </li>
            ))}
            {history.data?.length === 0 && <li className="text-ink-2">Not official yet.</li>}
          </ol>
        </div>
      </div>
    </Dialog>
  );
}

export function UnitDialog({ data, unit, parentId, onClose, onSave, busy }: { data: Snapshot; unit?: UnitData; parentId?: number | null; onClose: () => void; onSave: (u: UnitData) => void; busy?: boolean }) {
  const { t, nm } = useI18n();
  const types = useRefs('unit-types').data ?? [], locations = useRefs('locations').data ?? [], centres = useRefs('cost-centres').data ?? [];
  const root = data.units.find((u) => u.parentId === null);
  const [f, setF] = useState<UnitData>(unit ?? { code: '', nameEn: '', nameSi: null, nameTa: null, typeId: null, parentId: parentId ?? root?.id ?? null, locationId: null, costCentreId: null });
  const num = (v: string) => (v ? Number(v) : null);
  return (
    <FormDialog wide title={unit ? `${t('Edit')}: ${unit.nameEn}` : t('New unit')} onClose={onClose} onSubmit={() => onSave(f)} busy={busy} action="Add to draft">
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label={t('Code')} required maxLength={30} pattern="[A-Za-z0-9_.\/\-]+" disabled={!!unit} hint={unit ? 'The code is permanent' : 'Letters, digits and _ . / -'} value={f.code ?? ''} onChange={(e) => setF({ ...f, code: e.target.value })} />
        <SelectField label="Type" required value={f.typeId ?? ''} onChange={(e) => setF({ ...f, typeId: num(e.target.value) })}>
          <option value="" disabled>Choose a type</option>
          {types.filter((x) => (x.active && x.rank! > 0) || x.id === f.typeId).map((x) => <option key={x.id} value={x.id}>{nm(x)}</option>)}
        </SelectField>
        <TextField label="Name in English" wrap="sm:col-span-2" required maxLength={200} value={f.nameEn} onChange={(e) => setF({ ...f, nameEn: e.target.value })} />
        <TextField label="Name in Sinhala" lang="si" maxLength={200} value={f.nameSi ?? ''} onChange={(e) => setF({ ...f, nameSi: e.target.value || null })} />
        <TextField label="Name in Tamil" lang="ta" maxLength={200} value={f.nameTa ?? ''} onChange={(e) => setF({ ...f, nameTa: e.target.value || null })} />
        {!unit && (
          <SelectField label="Belongs to" wrap="sm:col-span-2" required value={f.parentId ?? ''} onChange={(e) => setF({ ...f, parentId: num(e.target.value) })}>
            {data.units.filter((u) => u.active).map((u) => <option key={u.id} value={u.id}>{nm(u)}</option>)}
          </SelectField>
        )}
        <SelectField label={t('Location')} value={f.locationId ?? ''} onChange={(e) => setF({ ...f, locationId: num(e.target.value) })}>
          <option value="">None</option>{locations.filter((x) => x.active || x.id === f.locationId).map((x) => <option key={x.id} value={x.id}>{nm(x)}</option>)}
        </SelectField>
        <SelectField label={t('Cost centre')} value={f.costCentreId ?? ''} onChange={(e) => setF({ ...f, costCentreId: num(e.target.value) })}>
          <option value="">None</option>{centres.filter((x) => x.active || x.id === f.costCentreId).map((x) => <option key={x.id} value={x.id}>{nm(x)}</option>)}
        </SelectField>
      </div>
    </FormDialog>
  );
}

export function DesignationDrawer({ id, data, editable, onClose, onPropose }: { id: number; data: Snapshot; editable: boolean; onClose: () => void; onPropose: Propose }) {
  const { t, nm } = useI18n();
  const d = data.designations.find((x) => x.id === id)!;
  const categories = byId(data.categories), units = byId(data.units);
  const history = useQuery({
    queryKey: ['designation-history', id],
    queryFn: () => api.get<{ from: string; lastDay: string | null; replacedSameDay: boolean; categoryId: number | null; changeNo: string | null; recordedBy: string }[]>(`/org/designations/${id}/history`),
  });
  const perUnit = new Map<number, number>();
  data.posts.filter((p) => p.designationId === id && p.status === 'ACTIVE').forEach((p) => perUnit.set(p.unitId, (perUnit.get(p.unitId) ?? 0) + 1));
  return (
    <Dialog side title={nm(d)} onClose={onClose}>
      <div className="space-y-6">
        <Facts rows={[[t('Code'), d.code], ['Category', d.categoryId ? nm(categories.get(d.categoryId)) : t('Uncategorized')],
          ['Approved posts', perUnit.size === 0 ? 'None' : <ul>{[...perUnit].map(([u, n]) => <li key={u}>{nm(units.get(u))}: {n}</li>)}</ul>]]} />
        {editable && <div className="rounded-xl bg-canvas p-4"><MoveTo label="Move to category" none={t('Uncategorized')} value={d.categoryId} options={data.categories.filter((c) => !c.closed).map((c) => ({ id: c.id, label: nm(c) }))}
          onMove={(to) => onPropose([{ type: 'CATEGORIZE_DESIGNATION', targetId: id, toId: to }], { onSuccess: onClose })} /></div>}
        <div>
          <h3 className="mb-2 font-bold">{t('History')}</h3>
          <ol className="space-y-2">
            {history.data?.map((h, i) => (
              <li key={i} className={`border-l-2 border-gold-pill pl-3 ${h.replacedSameDay ? 'text-ink-2' : ''}`}>
                <p className="font-semibold">{h.categoryId ? nm(categories.get(h.categoryId)) : t('Uncategorized')}</p>
                <p className="text-ink-2">{period(h.from, h.lastDay, h.replacedSameDay)}. {h.changeNo}, {h.recordedBy}</p>
              </li>
            ))}
            {history.data?.length === 0 && <li className="text-ink-2">Never categorized.</li>}
          </ol>
        </div>
      </div>
    </Dialog>
  );
}

export function CategoryDialog({ category, parentId = null, data, editable, onPropose, onClose }: { category?: Category; parentId?: number | null; data: Snapshot; editable: boolean; onPropose: Propose; onClose: () => void }) {
  const { t, nm } = useI18n();
  const [f, setF] = useState({
    code: category?.code ?? '', nameEn: category?.nameEn ?? '', nameSi: category?.nameSi ?? '', nameTa: category?.nameTa ?? '',
    parentId: category?.parentId ?? parentId as number | null, effectiveFrom: today(), closed: category?.closed ?? false,
  });
  const save = useSave(() => (category ? api.put('/org/categories/' + category.id, f) : api.post('/org/categories', f)), category ? 'Category saved.' : 'Category created.', onClose);
  if (category && !editable) {
    return <Dialog title={nm(category)} onClose={onClose}><Facts rows={[[t('Code'), category.code], ['Inside', nm(data.categories.find((c) => c.id === category.parentId))], [t('Status'), category.closed ? 'Closed' : 'Open']]} /></Dialog>;
  }
  const inside = category ? subtree(data.categories, category.id) : new Set<number>();
  return (
    <FormDialog title={category ? `${t('Edit')}: ${nm(category)}` : t('New category')} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <TextField label={t('Code')} required maxLength={30} pattern="[A-Za-z0-9_.\/\-]+" disabled={!!category} value={f.code} onChange={(e) => setF({ ...f, code: e.target.value })} />
      <TextField label="Name in English" required maxLength={200} value={f.nameEn} onChange={(e) => setF({ ...f, nameEn: e.target.value })} />
      <TextField label="Name in Sinhala" lang="si" maxLength={200} value={f.nameSi} onChange={(e) => setF({ ...f, nameSi: e.target.value })} />
      <TextField label="Name in Tamil" lang="ta" maxLength={200} value={f.nameTa} onChange={(e) => setF({ ...f, nameTa: e.target.value })} />
      {category ? <>
        <CheckField label="Closed: nothing new can be placed in it" checked={f.closed} onChange={(e) => setF({ ...f, closed: e.target.checked })} />
        <div className="rounded-xl bg-canvas p-4"><MoveTo label="Place inside" none="Top level" value={category.parentId} options={data.categories.filter((c) => !c.closed && !inside.has(c.id)).map((c) => ({ id: c.id, label: nm(c) }))}
          onMove={(to) => onPropose([{ type: 'MOVE_CATEGORY', targetId: category.id, toId: to }], { onSuccess: onClose })} /></div>
      </> : <>
        <SelectField label="Inside" value={f.parentId ?? ''} onChange={(e) => setF({ ...f, parentId: e.target.value ? Number(e.target.value) : null })}>
          <option value="">Top level</option>{data.categories.filter((c) => !c.closed).map((c) => <option key={c.id} value={c.id}>{nm(c)}</option>)}
        </SelectField>
        <TextField label="In use from" type="date" required value={f.effectiveFrom} onChange={(e) => setF({ ...f, effectiveFrom: e.target.value })} />
      </>}
    </FormDialog>
  );
}
