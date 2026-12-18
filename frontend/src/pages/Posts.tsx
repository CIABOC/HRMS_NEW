import { useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { api, type ChangeSet, type Coverage, type ItemInput } from '../api';
import { PostDrawer } from '../components/PostDrawer';
import { useI18n } from '../i18n';
import { byId, showDate, subtree, today, useCan, useRefs, useSave, useSnapshot } from '../lib';
import { CoverageBadge, DateInput, coverageLabel, Empty, Loading, Page } from '../ui';

export default function Posts() {
  const { t, nm } = useI18n();
  const can = useCan();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const [date, setDate] = useState(today());
  const [text, setText] = useState('');
  const [open, setOpen] = useState<number | null>(null);
  const snapshot = useSnapshot(date);
  const grades = byId(useRefs('grades').data);
  const get = (k: string) => params.get(k) ?? '';
  const set = (k: string, v: string) => setParams((p) => { if (v) p.set(k, v); else p.delete(k); return p; }, { replace: true });

  // Moving a post or changing its supervisor is a structure change, so it goes to a draft on the chart.
  const propose = useSave(async (items: ItemInput[]) => {
    const draft = await api.post<ChangeSet>('/org/change-sets', {});
    return api.post<ChangeSet>(`/org/change-sets/${draft.id}/items`, items).catch(async (e) => { await api.del('/org/change-sets/' + draft.id).catch(() => undefined); throw e; });
  }, null, (r) => navigate('/org?draft=' + r.id));

  if (!snapshot.data) return snapshot.isError ? <Empty>{snapshot.error.message}</Empty> : <Loading />;
  const data = snapshot.data;
  const units = byId(data.units), designations = byId(data.designations), posts = byId(data.posts);
  const inside = get('unit') ? subtree(data.units, Number(get('unit'))) : null;
  const q = text.trim().toLowerCase();
  const rows = data.posts.filter((p) => (!inside || inside.has(p.unitId)) && (!get('designation') || p.designationId === Number(get('designation')))
    && (!get('coverage') || p.coverage === get('coverage'))
    && (!q || p.postNo.toLowerCase().includes(q) || p.holders.some((h) => (h.name + ' ' + h.employeeNo).toLowerCase().includes(q))));

  return (
    <Page title={t('Establishment posts')}>
      <div className="flex flex-wrap items-end gap-3">
        <input type="search" aria-label={t('Search')} placeholder="Post number, employee name or number" className="input !w-72" value={text} onChange={(e) => setText(e.target.value)} />
        <select aria-label={t('Unit')} className="input !w-64" value={get('unit')} onChange={(e) => set('unit', e.target.value)}>
          <option value="">{t('Unit')}: {t('All')}</option>{data.units.map((u) => <option key={u.id} value={u.id}>{nm(u)}</option>)}
        </select>
        <select aria-label={t('Designation')} className="input !w-56" value={get('designation')} onChange={(e) => set('designation', e.target.value)}>
          <option value="">{t('Designation')}: {t('All')}</option>{data.designations.map((d) => <option key={d.id} value={d.id}>{nm(d)}</option>)}
        </select>
        <select aria-label={t('Status')} className="input !w-44" value={get('coverage')} onChange={(e) => set('coverage', e.target.value)}>
          <option value="">{t('Status')}: {t('All')}</option>{(['PERMANENT', 'ACTING', 'TEMPORARY', 'VACANT', 'FROZEN'] as Coverage[]).map((c) => <option key={c} value={c}>{t(coverageLabel[c])}</option>)}
        </select>
        <label className="flex items-center gap-2 font-semibold">{t('As of')} <DateInput className="input !w-auto" value={date} onChange={(e) => e.target.value && setDate(e.target.value)} /></label>
      </div>
      <p className="text-ink-2" role="status">{rows.length} of {data.posts.length} posts</p>
      <div className="card overflow-x-auto">
        {rows.length === 0 ? <Empty>{data.posts.length === 0 ? 'There are no approved posts on this date. Posts are created when a cadre increase is approved.' : 'No post matches these filters.'}</Empty> : (
          <table className="w-full">
            <thead><tr>{['Post', 'Designation', 'Grade', 'Unit', 'Status', 'Holder', 'Reports to'].map((h) => <th key={h} className="th">{t(h)}</th>)}</tr></thead>
            <tbody>
              {rows.map((p) => (
                <tr key={p.id} className="hover:bg-canvas">
                  <td className="td"><button className="link whitespace-nowrap" onClick={() => setOpen(p.id)}>{p.postNo}</button></td>
                  <td className="td">{nm(designations.get(p.designationId))}</td>
                  <td className="td whitespace-nowrap">{nm(grades.get(p.gradeId))}</td>
                  <td className="td">{nm(units.get(p.unitId))}</td>
                  <td className="td"><CoverageBadge coverage={p.coverage} /></td>
                  <td className="td">{p.holders.map((h) => <div key={h.occupancyId}>{h.name}{h.lastDay && <span className="text-ink-2"> until {showDate(h.lastDay)}</span>}</div>)}</td>
                  <td className="td whitespace-nowrap">{posts.get(p.reportsToId ?? -1)?.postNo}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
      {open && <PostDrawer id={open} data={data} inDraft={date !== today()} onClose={() => setOpen(null)} onPropose={can('ORG_EDIT') && date === today() ? propose.mutate : undefined} />}
    </Page>
  );
}
