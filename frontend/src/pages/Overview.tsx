import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { api, query, type CadreRow } from '../api';
import { useWaiting } from '../App';
import { useI18n } from '../i18n';
import { byId, showDate, today, useSnapshot } from '../lib';
import { Empty, Loading, Page } from '../ui';

export default function Overview() {
  const { t, nm } = useI18n();
  const report = useQuery({ queryKey: ['cadre-report', today(), 'DIVISION'], queryFn: () => api.get<CadreRow[]>('/cadre/report' + query({ asOf: today(), groupBy: 'DIVISION' })) });
  const snapshot = useSnapshot(today());
  const waiting = useWaiting();
  if (report.isPending || snapshot.isPending) return <Loading />;
  if (report.isError || snapshot.isError) return <Empty>{(report.error ?? snapshot.error)?.message}</Empty>;

  const units = byId(snapshot.data.units), designations = byId(snapshot.data.designations);
  const sum = (k: 'approved' | 'filled' | 'vacant' | 'acting' | 'temporary' | 'excess') => report.data.reduce((n, r) => n + r[k], 0);
  const soon = snapshot.data.posts.flatMap((p) => p.holders.filter((h) => h.basis === 'PERMANENT' && h.lastDay).map((h) => ({ p, h })))
    .sort((a, b) => a.h.lastDay!.localeCompare(b.h.lastDay!)).slice(0, 8);
  const rows = [...report.data].sort((a, b) => b.approved - a.approved);
  const submitted = [
    ...waiting.sets.filter((s) => s.status === 'SUBMITTED').map((s) => ({ key: 's' + s.id, to: '/org?draft=' + s.id, no: s.changeNo, text: s.title, date: s.effectiveDate })),
    ...waiting.requests.filter((r) => r.status === 'SUBMITTED').map((r) => ({ key: 'r' + r.id, to: '/cadre/requests/' + r.id, no: r.requestNo, text: `${r.line}: ${r.oldCount} to ${r.newCount}`, date: r.effectiveDate })),
  ];

  return (
    <Page title={t('Overview')} actions={<span className="text-ink-2">{t('As of')} {showDate(today())}</span>}>
      <dl className="card grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5">
        {([[t('Approved'), sum('approved')], [t('Filled'), sum('filled')], [t('Vacant'), sum('vacant')], [t('Acting') + ' / ' + t('Temporary'), sum('acting') + sum('temporary')], [t('Excess'), sum('excess')]] as const).map(([k, v]) => (
          <div key={k} className="p-4"><dt className="text-ink-2">{k}</dt><dd className="text-3xl font-bold tracking-tight">{v}</dd></div>
        ))}
      </dl>

      <div className="grid items-start gap-4 xl:grid-cols-[1.7fr_1fr]">
        <section className="card overflow-x-auto">
          <h2 className="px-4 pt-4 pb-2 text-lg font-bold">{t('Cadre versus actual')}</h2>
          {rows.length === 0 ? <Empty>No approved cadre has been entered yet. <Link className="link" to="/cadre">Request the first cadre numbers</Link></Empty> : (
            <table className="w-full">
              <thead><tr><th className="th">{t('Division')}</th><th className="th w-2/5">{t('Filled')} / {t('Approved')}</th><th className="th num">{t('Filled')}</th><th className="th num">{t('Approved')}</th><th className="th num">{t('Vacant')}</th></tr></thead>
              <tbody>
                {rows.map((r) => {
                  const max = Math.max(...rows.map((x) => Math.max(x.approved, x.filled)));
                  return (
                    <tr key={r.unitId} title={`${r.unit}: ${r.filled} of ${r.approved} filled, ${r.vacant} vacant`} className="hover:bg-canvas">
                      <td className="td"><Link className="hover:underline" to={`/posts?unit=${r.unitId}`}>{nm(units.get(r.unitId!)) || r.unit}</Link></td>
                      <td className="td !align-middle">
                        <div className="relative h-2.5" aria-hidden>
                          <div className="absolute inset-y-0 left-0 rounded-r bg-[#d9e2ea]" style={{ width: `${(r.approved / max) * 100}%` }} />
                          <div className="absolute inset-y-0 left-0 rounded-r bg-teal-bar" style={{ width: `${(r.filled / max) * 100}%` }} />
                        </div>
                      </td>
                      <td className="td num">{r.filled}</td><td className="td num">{r.approved}</td><td className={`td num ${r.vacant ? 'font-semibold text-red-ink' : 'text-ink-2'}`}>{r.vacant}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          )}
        </section>

        <div className="space-y-4">
          <section className="card p-4">
            <h2 className="mb-2 text-lg font-bold">{t('Waiting for approval')}</h2>
            {submitted.length === 0 ? <p className="text-ink-2">Nothing is waiting.</p> : (
              <ul className="divide-y divide-rule">
                {submitted.map((s) => (
                  <li key={s.key} className="py-2"><Link to={s.to} className="link">{s.text}</Link>
                    <p className="text-ink-2">{s.no}, effective {showDate(s.date)}</p></li>
                ))}
              </ul>
            )}
          </section>
          <section className="card p-4">
            <h2 className="mb-2 text-lg font-bold">{t('Posts falling vacant')}</h2>
            {soon.length === 0 ? <p className="text-ink-2">No holder has a recorded last day.</p> : (
              <ul className="divide-y divide-rule">
                {soon.map(({ p, h }) => (
                  <li key={h.occupancyId} className="py-2"><b>{p.postNo}</b> {nm(designations.get(p.designationId))}, {nm(units.get(p.unitId))}
                    <p className="text-ink-2">{h.name} leaves after {showDate(h.lastDay)}</p></li>
                ))}
              </ul>
            )}
          </section>
        </div>
      </div>
    </Page>
  );
}
