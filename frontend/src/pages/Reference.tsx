import { Plus } from 'lucide-react';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { api, type Ref } from '../api';
import { useI18n } from '../i18n';
import { useCan, useRefs, useSave, type RefKind } from '../lib';
import { Badge, Button, CheckField, Empty, FormDialog, Loading, Page, Tabs, TextField } from '../ui';

export default function Reference() {
  const { t } = useI18n();
  const can = useCan();
  const [params, setParams] = useSearchParams();
  const kind = (params.get('list') ?? 'designations') as RefKind;
  const list = useRefs(kind);
  const [edit, setEdit] = useState<Ref | 'new' | null>(null);
  return (
    <Page title={t('Reference data')} actions={can('MASTER_EDIT') && <Button look="primary" onClick={() => setEdit('new')}><Plus className="size-4" /> {t('Add')}</Button>}>
      <Tabs<RefKind> tabs={[['designations', t('Designations')], ['grades', t('Grades')], ['unit-types', t('Unit types')], ['locations', t('Locations')], ['cost-centres', t('Cost centres')]]} value={kind} onChange={(k) => setParams({ list: k }, { replace: true })} />
      <div className="card overflow-x-auto">
        {list.isPending ? <Loading /> : list.isError ? <Empty>{list.error.message}</Empty> : list.data.length === 0 ? <Empty>This list is empty.</Empty> : (
          <table className="w-full">
            <thead><tr><th className="th">{t('Code')}</th><th className="th">English</th><th className="th">සිංහල</th><th className="th">தமிழ்</th>{kind === 'unit-types' && <th className="th num">Rank</th>}<th className="th num">Order</th><th className="th">{t('Status')}</th><th className="th"><span className="sr-only">Actions</span></th></tr></thead>
            <tbody>{list.data.map((r) => (
              <tr key={r.id} className="hover:bg-canvas"><td className="td font-semibold">{r.code}</td><td className="td">{r.nameEn}</td><td className="td" lang="si">{r.nameSi}</td><td className="td" lang="ta">{r.nameTa}</td>{kind === 'unit-types' && <td className="td num">{r.rank}</td>}<td className="td num">{r.sortOrder}</td>
                <td className="td">{r.active ? <Badge tone="green">{t('Active')}</Badge> : <Badge tone="grey">Inactive</Badge>}</td><td className="td num">{can('MASTER_EDIT') && <Button look="quiet" className="!py-0" onClick={() => setEdit(r)}>{t('Edit')}</Button>}</td></tr>
            ))}</tbody>
          </table>
        )}
      </div>
      {edit && <RefForm kind={kind} item={edit === 'new' ? undefined : edit} next={(list.data?.length ?? 0) + 1} onClose={() => setEdit(null)} />}
    </Page>
  );
}

export function RefForm({ kind, item, next, onClose }: { kind: RefKind; item?: Ref; next: number; onClose: () => void }) {
  const { t } = useI18n();
  const [f, setF] = useState({ code: item?.code ?? '', nameEn: item?.nameEn ?? '', nameSi: item?.nameSi ?? '', nameTa: item?.nameTa ?? '', sortOrder: item?.sortOrder ?? next, active: item?.active ?? true, rank: item?.rank ?? 40, allowsNesting: item?.allowsNesting ?? false });
  const body = kind === 'unit-types' ? f : { ...f, rank: null, allowsNesting: null };
  const save = useSave(() => (item ? api.put(`/master/${kind}/${item.id}`, body) : api.post('/master/' + kind, body)), 'Saved.', onClose);
  return (
    <FormDialog title={item ? `${t('Edit')}: ${item.nameEn}` : t('Add')} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <TextField label={t('Code')} required maxLength={30} pattern="[A-Za-z0-9_.\/\-]+" hint={kind === 'designations' ? 'New post numbers start with it, for example AD-001' : undefined} value={f.code} onChange={(e) => setF({ ...f, code: e.target.value })} />
      <TextField label="Name in English" required maxLength={200} value={f.nameEn} onChange={(e) => setF({ ...f, nameEn: e.target.value })} />
      <TextField label="Name in Sinhala" lang="si" maxLength={200} value={f.nameSi} onChange={(e) => setF({ ...f, nameSi: e.target.value })} />
      <TextField label="Name in Tamil" lang="ta" maxLength={200} value={f.nameTa} onChange={(e) => setF({ ...f, nameTa: e.target.value })} />
      {kind === 'unit-types' && <>
        <TextField label="Rank" type="number" required min={1} max={1000} disabled={!!item} hint="A unit can only sit under a type with a lower rank. Fixed once created." value={f.rank} onChange={(e) => setF({ ...f, rank: Number(e.target.value) })} />
        <CheckField label="May also sit under its own type" checked={f.allowsNesting} onChange={(e) => setF({ ...f, allowsNesting: e.target.checked })} />
      </>}
      <TextField label="Display order" type="number" required value={f.sortOrder} onChange={(e) => setF({ ...f, sortOrder: Number(e.target.value) })} />
      <CheckField label="Active: can be chosen for new records" checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />
    </FormDialog>
  );
}
