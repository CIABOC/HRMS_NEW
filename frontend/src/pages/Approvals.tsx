import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, type ActiveItem, type RequestStatus } from '../api';
import { useInbox, useWaiting } from '../App';
import { useI18n } from '../i18n';
import { showDate, showTime, useCan } from '../lib';
import { Empty, Loading, Page, StatusBadge } from '../ui';

const filters = ['SUBMITTED', 'DRAFT', 'RETURNED', 'APPROVED', 'REJECTED', 'DISCARDED'] as RequestStatus[];

/** How long something has waited, in whole days. */
const waited = (since: string) => {
  const days = Math.floor((Date.now() - new Date(since).getTime()) / 86_400_000);
  return days <= 0 ? 'Today' : days === 1 ? '1 day' : `${days} days`;
};

export default function Approvals() {
  const { t } = useI18n();
  const can = useCan();
  const inbox = useInbox();
  return (
    <Page title={t('Approvals')}>
      <section className="space-y-2">
        <h2 className="text-lg font-bold text-navy-deep">Waiting for your decision</h2>
        <div className="card overflow-x-auto">
          {inbox.isPending ? <Loading /> : inbox.isError ? <Empty>{inbox.error.message}</Empty> : inbox.data.length === 0 ? <Empty>Nothing is waiting for your decision.</Empty> : (
            <table className="w-full">
              <thead><tr><th className="th">Request</th><th className="th">Kind</th><th className="th">Subject</th><th className="th">Stage</th><th className="th">Sent by</th><th className="th">Waiting</th></tr></thead>
              <tbody>{inbox.data.map((i) => (
                <tr key={i.taskId} className="hover:bg-canvas">
                  <td className="td whitespace-nowrap"><Link className="link font-semibold" to={i.link}>{i.subjectRef}</Link></td>
                  <td className="td">{i.processName}</td>
                  <td className="td">{i.title}{i.actingFor && <span className="block text-[12.5px] text-ink-2">Acting for {i.actingFor}</span>}</td>
                  <td className="td">{i.stageNo}: {i.step}</td>
                  <td className="td">{i.startedBy}<span className="block text-[12.5px] text-ink-2">{showTime(i.startedAt)}</span></td>
                  <td className="td whitespace-nowrap">{waited(i.waitingSince)}</td>
                </tr>
              ))}</tbody>
            </table>
          )}
        </div>
      </section>
      {(can('WORKFLOW_ADMIN') || can('AUDIT_VIEW')) && <Backlog />}
      {can('ORG_VIEW') && <AllRequests />}
    </Page>
  );
}

/** Every request waiting for approval and who can decide it, to spot what is stuck. */
function Backlog() {
  const active = useQuery({ queryKey: ['workflow-active'], queryFn: () => api.get<ActiveItem[]>('/workflow/active') });
  return (
    <section className="space-y-2">
      <h2 className="text-lg font-bold text-navy-deep">Everything waiting for approval</h2>
      <div className="card overflow-x-auto">
        {active.isPending ? <Loading /> : active.isError ? <Empty>{active.error.message}</Empty> : active.data.length === 0 ? <Empty>Nothing is waiting for approval.</Empty> : (
          <table className="w-full">
            <thead><tr><th className="th">Request</th><th className="th">Kind</th><th className="th">Subject</th><th className="th">Stage</th><th className="th">Can be decided by</th><th className="th">Waiting</th></tr></thead>
            <tbody>{active.data.map((a) => (
              <tr key={a.instanceId} className="hover:bg-canvas">
                <td className="td whitespace-nowrap"><Link className="link font-semibold" to={a.link}>{a.subjectRef}</Link></td>
                <td className="td">{a.processName}</td>
                <td className="td">{a.title}</td>
                <td className="td">{a.currentStage}: {a.waiting.map((w) => w.step).join(' + ')}</td>
                <td className="td">{a.waiting.map((w) => (
                  <span key={w.id} className="block">{w.waitingFor.length ? w.waitingFor.join(', ') : <b className="text-red-ink">No one: forward it</b>}</span>
                ))}</td>
                <td className="td whitespace-nowrap">{waited(a.startedAt)}</td>
              </tr>
            ))}</tbody>
          </table>
        )}
      </div>
    </section>
  );
}

function AllRequests() {
  const { t } = useI18n();
  const { sets, requests, pending } = useWaiting();
  const [status, setStatus] = useState<string>('SUBMITTED');
  if (pending) return <Loading />;
  const rows = [
    ...sets.map((s) => ({ key: 's' + s.id, to: '/org?draft=' + s.id, no: s.changeNo, kind: 'Structure', text: `${s.title} (${s.itemCount} ${s.itemCount === 1 ? 'change' : 'changes'})`, ...pick(s) })),
    ...requests.map((r) => ({ key: 'r' + r.id, to: '/cadre/requests/' + r.id, no: r.requestNo, kind: 'Cadre', text: `${r.line}: ${r.oldCount} to ${r.newCount}`, ...pick(r) })),
  ].filter((r) => !status || r.status === status).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
  return (
    <section className="space-y-2">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-lg font-bold text-navy-deep">Structure and cadre requests</h2>
        <label className="flex items-center gap-2 font-semibold">{t('Status')}
          <select className="input !w-auto" value={status} onChange={(e) => setStatus(e.target.value)}><option value="">{t('All')}</option>{filters.map((s) => <option key={s} value={s}>{s === 'SUBMITTED' ? t('Waiting for approval') : t(s.charAt(0) + s.slice(1).toLowerCase())}</option>)}</select>
        </label>
      </div>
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
    </section>
  );
}

const pick = <T extends { status: RequestStatus; effectiveDate: string; createdBy: string; createdAt: string; submittedAt: string | null; decidedBy: string | null }>(r: T) =>
  ({ status: r.status, effectiveDate: r.effectiveDate, createdBy: r.createdBy, createdAt: r.createdAt, submittedAt: r.submittedAt, decidedBy: r.decidedBy });
