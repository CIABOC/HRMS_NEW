import { useState } from 'react';
import { Link } from 'react-router-dom';
import type { RequestStatus } from '../api';
import { useWaiting } from '../App';
import { useI18n } from '../i18n';
import { showDate, showTime } from '../lib';
import { Empty, Loading, Page, StatusBadge } from '../ui';

const filters = ['SUBMITTED', 'DRAFT', 'RETURNED', 'APPROVED', 'REJECTED', 'DISCARDED'] as RequestStatus[];

export default function Approvals() {
  const { t } = useI18n();
  const { sets, requests, pending } = useWaiting();
  const [status, setStatus] = useState<string>('SUBMITTED');
  if (pending) return <Loading />;
  const rows = [
    ...sets.map((s) => ({ key: 's' + s.id, to: '/org?draft=' + s.id, no: s.changeNo, kind: 'Structure', text: `${s.title} (${s.itemCount} ${s.itemCount === 1 ? 'change' : 'changes'})`, ...pick(s) })),
    ...requests.map((r) => ({ key: 'r' + r.id, to: '/cadre/requests/' + r.id, no: r.requestNo, kind: 'Cadre', text: `${r.line}: ${r.oldCount} to ${r.newCount}`, ...pick(r) })),
  ].filter((r) => !status || r.status === status).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  return (
    <Page title={t('Approvals')} actions={
      <label className="flex items-center gap-2 font-semibold">{t('Status')}
        <select className="input !w-auto" value={status} onChange={(e) => setStatus(e.target.value)}><option value="">{t('All')}</option>{filters.map((s) => <option key={s} value={s}>{s === 'SUBMITTED' ? t('Waiting for approval') : t(s.charAt(0) + s.slice(1).toLowerCase())}</option>)}</select>
      </label>}>
      <div className="card overflow-x-auto">
        {rows.length === 0 ? <Empty>{status === 'SUBMITTED' ? 'Nothing is waiting for approval.' : 'No requests with this status.'}</Empty> : (
          <table className="w-full">
            <thead><tr><th className="th">Request</th><th className="th">Kind</th><th className="th">Change</th><th className="th">{t('Effective date')}</th><th className="th">{t('Status')}</th><th className="th">Prepared by</th><th className="th">{t('Submitted')}</th><th className="th">Decided by</th></tr></thead>
            <tbody>{rows.map((r) => (
              <tr key={r.key} className="hover:bg-canvas"><td className="td"><Link className="link whitespace-nowrap" to={r.to}>{r.no}</Link></td><td className="td">{r.kind}</td><td className="td">{r.text}</td><td className="td whitespace-nowrap">{showDate(r.effectiveDate)}</td><td className="td"><StatusBadge status={r.status} /></td><td className="td">{r.createdBy}</td><td className="td whitespace-nowrap">{showTime(r.submittedAt)}</td><td className="td">{r.decidedBy}</td></tr>
            ))}</tbody>
          </table>
        )}
      </div>
    </Page>
  );
}

const pick = <T extends { status: RequestStatus; effectiveDate: string; createdBy: string; createdAt: string; submittedAt: string | null; decidedBy: string | null }>(r: T) =>
  ({ status: r.status, effectiveDate: r.effectiveDate, createdBy: r.createdBy, createdAt: r.createdAt, submittedAt: r.submittedAt, decidedBy: r.decidedBy });
