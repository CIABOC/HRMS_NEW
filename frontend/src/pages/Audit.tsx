import { useQuery } from '@tanstack/react-query';
import { Fragment, useState } from 'react';
import { api, query, type AuditRow } from '../api';
import { useI18n } from '../i18n';
import { showTime, words } from '../lib';
import { Button, Empty, Loading, Page } from '../ui';

const kinds = ['Structure change', 'UNIT', 'POST', 'DESIGNATION', 'CATEGORY', 'Cadre change', 'Cadre report', 'Posting', 'Employee', 'Attachment', 'Designation', 'Grade', 'Unit type', 'Location', 'Cost centre', 'User'];
const kindLabel = (k: string) => (k === 'DESIGNATION' ? 'Designation category' : k === 'CATEGORY' ? 'Position category' : words(k));

export default function Audit() {
  const { t } = useI18n();
  const [entityType, setType] = useState('');
  const [text, setText] = useState('');
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<number | null>(null);
  const list = useQuery({
    queryKey: ['audit', entityType, text, page],
    queryFn: () => api.get<{ rows: AuditRow[]; total: number; page: number; pages: number }>('/audit' + query({ entityType, q: text, page })),
    placeholderData: (p) => p,
  });
  return (
    <Page title={t('Audit trail')}>
      <div className="flex flex-wrap items-center gap-3">
        <input type="search" aria-label={t('Search')} placeholder="User or text" className="input !w-72" value={text} onChange={(e) => { setText(e.target.value); setPage(0); }} />
        <select aria-label="Kind of record" className="input !w-60" value={entityType} onChange={(e) => { setType(e.target.value); setPage(0); }}><option value="">All records</option>{kinds.map((k) => <option key={k} value={k}>{kindLabel(k)}</option>)}</select>
        {list.data && <span className="text-ink-2">{list.data.total} entries</span>}
      </div>
      <div className="card overflow-x-auto">
        {list.isPending ? <Loading /> : list.isError ? <Empty>{list.error.message}</Empty> : list.data.rows.length === 0 ? <Empty>No entries match.</Empty> : (
          <table className="w-full">
            <thead><tr><th className="th">Time</th><th className="th">User</th><th className="th">Action</th><th className="th">What happened</th><th className="th">{t('Reason')}</th><th className="th">Address</th></tr></thead>
            <tbody>{list.data.rows.map((a) => (
              <Fragment key={a.id}>
                <tr className="hover:bg-canvas"><td className="td whitespace-nowrap">{showTime(a.occurredAt)}</td><td className="td">{a.username}</td><td className="td">{words(a.action)}</td>
                  <td className="td">{a.summary}{a.details && <button className="link ml-2" aria-expanded={open === a.id} onClick={() => setOpen(open === a.id ? null : a.id)}>Details</button>}</td><td className="td">{a.reason}</td><td className="td whitespace-nowrap">{a.ipAddress}</td></tr>
                {open === a.id && <tr><td colSpan={6} className="td bg-canvas"><pre className="overflow-x-auto text-[12.5px] whitespace-pre-wrap">{JSON.stringify(a.details, null, 2)}</pre></td></tr>}
              </Fragment>
            ))}</tbody>
          </table>
        )}
      </div>
      {list.data && list.data.pages > 1 && (
        <div className="flex items-center justify-center gap-3"><Button disabled={page === 0} onClick={() => setPage(page - 1)}>Newer</Button><span>Page {page + 1} of {list.data.pages}</span><Button disabled={page + 1 >= list.data.pages} onClick={() => setPage(page + 1)}>Older</Button></div>
      )}
    </Page>
  );
}
