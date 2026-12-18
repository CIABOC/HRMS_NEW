import { useQuery } from '@tanstack/react-query';
import { Download, Plus } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { api, query, type CadreHistoryRow, type CadreRequest, type CadreRow } from '../api';
import { useI18n } from '../i18n';
import { showDate, today, useCan, useRefs, useSnapshot } from '../lib';
import { Button, DateInput, Empty, Loading, Page, StatusBadge, Tabs } from '../ui';

type Tab = 'report' | 'requests' | 'history';

export default function Cadre() {
  const { t } = useI18n();
  const can = useCan();
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const tab = (params.get('tab') ?? 'report') as Tab;
  return (
    <Page title={t('Cadre')} actions={can('CADRE_EDIT') && <Button look="primary" onClick={() => navigate('/cadre/requests/new')}><Plus className="size-4" /> {t('New cadre change')}</Button>}>
      <Tabs tabs={[['report', t('Cadre versus actual')], ['requests', t('Change requests')], ['history', t('History')]]} value={tab} onChange={(k) => setParams({ tab: k }, { replace: true })} />
      {tab === 'report' && <Report />}
      {tab === 'requests' && <Requests />}
      {tab === 'history' && <HistoryTable />}
    </Page>
  );
}

const ExportLink = ({ href }: { href: string }) => {
  const { t } = useI18n();
  const can = useCan();
  return can('EXPORT') ? <a href={'/api' + href} className="ml-auto inline-flex items-center gap-1.5 rounded-lg border border-[#b9c4d3] bg-white px-3 py-2 font-semibold hover:bg-canvas"><Download className="size-4" /> {t('Export CSV')}</a> : null;
};

const groupings = [['LINE', 'Unit, designation and grade'], ['DESIGNATION', 'Designation'], ['UNIT', 'Unit'], ['DIVISION', 'Division'], ['GRADE', 'Grade']] as const;

function Report() {
  const { t } = useI18n();
  const [date, setDate] = useState(today());
  const [groupBy, setGroupBy] = useState<string>('LINE');
  const q = query({ asOf: date, groupBy });
  const report = useQuery({ queryKey: ['cadre-report', date, groupBy], queryFn: () => api.get<CadreRow[]>('/cadre/report' + q), placeholderData: (p) => p });
  const rows = report.data ?? [];
  const show = { unit: groupBy !== 'DESIGNATION' && groupBy !== 'GRADE', designation: groupBy === 'LINE' || groupBy === 'DESIGNATION', grade: groupBy === 'LINE' || groupBy === 'GRADE' };
  const numbers = ['approved', 'filled', 'vacant', 'acting', 'temporary', 'frozen', 'excess'] as const;
  const heads = ['Approved', 'Filled', 'Vacant', 'Acting', 'Temporary', 'Frozen', 'Excess'];
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <label className="flex items-center gap-2 font-semibold">{t('As of')} <DateInput className="input !w-auto" value={date} onChange={(e) => e.target.value && setDate(e.target.value)} /></label>
        <label className="flex items-center gap-2 font-semibold">Group by
          <select className="input !w-auto" value={groupBy} onChange={(e) => setGroupBy(e.target.value)}>{groupings.map(([k, l]) => <option key={k} value={k}>{t(l)}</option>)}</select>
        </label>
        <ExportLink href={'/cadre/report.csv' + q} />
      </div>
      <div className="card overflow-x-auto">
        {report.isPending ? <Loading /> : report.isError ? <Empty>{report.error.message}</Empty> : rows.length === 0 ? <Empty>No approved cadre is in force on {showDate(date)}.</Empty> : (
          <table className="w-full">
            <thead><tr>{show.unit && <th className="th">{t('Unit')}</th>}{show.designation && <th className="th">{t('Designation')}</th>}{show.grade && <th className="th">{t('Grade')}</th>}{heads.map((h) => <th key={h} className="th num">{t(h)}</th>)}</tr></thead>
            <tbody>
              {rows.map((r) => (
                <tr key={`${r.unitId}-${r.designationId}-${r.gradeId}`} className="hover:bg-canvas">
                  {show.unit && <td className="td">{r.unit}</td>}{show.designation && <td className="td">{r.designation}</td>}{show.grade && <td className="td whitespace-nowrap">{r.grade}</td>}
                  {numbers.map((n) => <td key={n} className={`td num ${r[n] === 0 ? 'text-ink-2' : n === 'vacant' || n === 'excess' ? 'font-semibold text-red-ink' : ''}`}>{r[n]}</td>)}
                </tr>
              ))}
            </tbody>
            <tfoot><tr className="font-bold"><td className="td" colSpan={Number(show.unit) + Number(show.designation) + Number(show.grade)}>Total</td>{numbers.map((n) => <td key={n} className="td num">{rows.reduce((s, r) => s + r[n], 0)}</td>)}</tr></tfoot>
          </table>
        )}
      </div>
      <p className="text-ink-2">Only permanent holders count as filled. An acting or temporarily covered post is still vacant.</p>
    </>
  );
}

function Requests() {
  const { t } = useI18n();
  const list = useQuery({ queryKey: ['cadre-requests'], queryFn: () => api.get<CadreRequest[]>('/cadre/requests') });
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>{list.error.message}</Empty>;
  return (
    <div className="card overflow-x-auto">
      {list.data.length === 0 ? <Empty>No cadre change has been requested yet.</Empty> : (
        <table className="w-full">
          <thead><tr><th className="th">Request</th><th className="th">Cadre</th><th className="th num">From</th><th className="th num">To</th><th className="th">{t('Effective date')}</th><th className="th">{t('Status')}</th><th className="th">Prepared by</th></tr></thead>
          <tbody>{list.data.map((r) => (
            <tr key={r.id} className="hover:bg-canvas"><td className="td"><Link className="link whitespace-nowrap" to={'/cadre/requests/' + r.id}>{r.requestNo}</Link></td><td className="td">{r.line}</td><td className="td num">{r.oldCount}</td><td className="td num">{r.newCount}</td><td className="td whitespace-nowrap">{showDate(r.effectiveDate)}</td><td className="td"><StatusBadge status={r.status} /></td><td className="td">{r.createdBy}</td></tr>
          ))}</tbody>
        </table>
      )}
    </div>
  );
}

function HistoryTable() {
  const { t, nm } = useI18n();
  const [designationId, setDesignation] = useState('');
  const [unitId, setUnit] = useState('');
  const designations = useRefs('designations').data ?? [];
  const units = useSnapshot(today()).data?.units ?? [];
  const q = query({ designationId, unitId });
  const list = useQuery({ queryKey: ['cadre-history', designationId, unitId], queryFn: () => api.get<CadreHistoryRow[]>('/cadre/history' + q), placeholderData: (p) => p });
  return (
    <>
      <div className="flex flex-wrap gap-3">
        <select aria-label={t('Designation')} className="input !w-56" value={designationId} onChange={(e) => setDesignation(e.target.value)}><option value="">{t('Designation')}: {t('All')}</option>{designations.map((d) => <option key={d.id} value={d.id}>{nm(d)}</option>)}</select>
        <select aria-label={t('Unit')} className="input !w-64" value={unitId} onChange={(e) => setUnit(e.target.value)}><option value="">{t('Unit')}: {t('All')}</option>{units.map((u) => <option key={u.id} value={u.id}>{nm(u)}</option>)}</select>
        <ExportLink href={'/cadre/history.csv' + q} />
      </div>
      <div className="card overflow-x-auto">
        {list.isPending ? <Loading /> : !list.data?.length ? <Empty>No approved numbers recorded.</Empty> : (
          <table className="w-full">
            <thead><tr><th className="th">In force</th><th className="th">{t('Unit')}</th><th className="th">{t('Designation')}</th><th className="th">{t('Grade')}</th><th className="th num">Before</th><th className="th num">{t('Approved')}</th><th className="th">{t('Approving authority')}</th></tr></thead>
            <tbody>{list.data.map((h, i) => (
              <tr key={i} className={h.replacedSameDay ? 'text-ink-2' : ''}>
                <td className="td whitespace-nowrap">{h.replacedSameDay ? <>{showDate(h.from)}<br />replaced the same day</> : <>{showDate(h.from)}{h.lastDay ? <> to {showDate(h.lastDay)}</> : ' onwards'}</>}</td>
                <td className="td">{h.unit}</td><td className="td">{h.designation}</td><td className="td whitespace-nowrap">{h.grade}</td><td className="td num">{h.previous}</td><td className="td num font-semibold">{h.approved}</td>
                <td className="td">{h.approvingAuthority}{h.referenceNo && `, ${h.referenceNo}`}<div className="text-ink-2">{h.sourceNo}, approved by {h.approvedBy}</div>{h.exceptionReason && <div className="text-red-ink">Exception: {h.exceptionReason}</div>}</td>
              </tr>
            ))}</tbody>
          </table>
        )}
      </div>
    </>
  );
}
