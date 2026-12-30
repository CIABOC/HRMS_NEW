import { useQuery } from '@tanstack/react-query';
import { ExternalLink, Plus } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, type AdvertStatus, type AdvertSummary, type ApplicationStatus } from '../../api';
import { useI18n } from '../../i18n';
import { showDate, useCan } from '../../lib';
import { Badge, Button, Empty, Loading, Page, Tabs } from '../../ui';

const advertTone: Record<AdvertStatus, 'grey' | 'blue' | 'amber' | 'green' | 'red' | 'gold'> = {
  DRAFT: 'grey', SUBMITTED: 'blue', RETURNED: 'amber', REJECTED: 'red', APPROVED: 'green', PUBLISHED: 'gold', CLOSED: 'grey', WITHDRAWN: 'grey',
};
const advertLabel: Record<AdvertStatus, string> = {
  DRAFT: 'Draft', SUBMITTED: 'Waiting for approval', RETURNED: 'Returned', REJECTED: 'Rejected', APPROVED: 'Approved, not published',
  PUBLISHED: 'Published', CLOSED: 'Closed', WITHDRAWN: 'Withdrawn',
};
export const AdvertBadge = ({ status, accepting }: { status: AdvertStatus; accepting?: boolean }) => {
  const { t } = useI18n();
  if (status === 'PUBLISHED' && accepting === false) return <Badge tone="grey">{t('Closing date passed')}</Badge>;
  return <Badge tone={advertTone[status]}>{t(advertLabel[status])}</Badge>;
};

const applicationTone: Record<ApplicationStatus, 'grey' | 'blue' | 'green' | 'red' | 'gold'> = {
  RECEIVED: 'blue', SHORTLISTED: 'gold', NOT_SHORTLISTED: 'grey', SELECTED: 'green', NOT_SELECTED: 'red',
};
export const applicationLabel: Record<ApplicationStatus, string> = {
  RECEIVED: 'New', SHORTLISTED: 'Shortlisted', NOT_SHORTLISTED: 'Not shortlisted', SELECTED: 'Selected', NOT_SELECTED: 'Not selected',
};
export const ApplicationBadge = ({ status }: { status: ApplicationStatus }) => {
  const { t } = useI18n();
  return <Badge tone={applicationTone[status]}>{t(applicationLabel[status])}</Badge>;
};

const current = (a: AdvertSummary) => !['CLOSED', 'WITHDRAWN', 'REJECTED'].includes(a.status);

export default function Recruitment() {
  const { t } = useI18n();
  const can = useCan();
  const navigate = useNavigate();
  const [tab, setTab] = useState<'current' | 'all'>('current');
  const list = useQuery({ queryKey: ['adverts'], queryFn: () => api.get<AdvertSummary[]>('/recruitment/adverts') });
  const rows = (list.data ?? []).filter((a) => tab === 'all' || current(a));
  return (
    <Page title={t('Recruitment')} actions={<>
      <a href="/careers" target="_blank" rel="noreferrer" className="link inline-flex items-center gap-1">{t('Public careers page')} <ExternalLink className="size-3.5" /></a>
      {can('RECRUITMENT_MANAGE') && <Button look="primary" onClick={() => navigate('/recruitment/new')}><Plus className="size-4" /> {t('New job advert')}</Button>}
    </>}>
      <p className="max-w-3xl text-ink-2">
        {t('A job advert names vacant posts. Once it is approved, publish it: it then appears on the public careers page, where applicants apply with their CV until the closing date.')}
      </p>
      <Tabs tabs={[['current', t('Current')], ['all', t('All adverts')]]} value={tab} onChange={setTab} />
      <div className="card overflow-x-auto">
        {list.isPending ? <Loading /> : list.isError ? <Empty>{list.error.message}</Empty> : rows.length === 0 ? (
          <Empty>{tab === 'current' ? t('There are no current job adverts.') : t('No job adverts yet.')}</Empty>
        ) : (
          <table className="w-full">
            <thead><tr>
              <th className="th">{t('Advert no.')}</th><th className="th">{t('Title')}</th><th className="th">{t('Designation')}</th>
              <th className="th num">{t('Posts')}</th><th className="th">{t('Closing date')}</th><th className="th">{t('Status')}</th><th className="th num">{t('Applications')}</th>
            </tr></thead>
            <tbody>
              {rows.map((a) => (
                <tr key={a.id} className="hover:bg-canvas">
                  <td className="td whitespace-nowrap"><Link className="link" to={`/recruitment/${a.id}`}>{a.advertNo}</Link></td>
                  <td className="td">{a.title}</td>
                  <td className="td">{a.designation}</td>
                  <td className="td num">{a.posts}</td>
                  <td className="td whitespace-nowrap">{showDate(a.closingDate)}</td>
                  <td className="td"><AdvertBadge status={a.status} accepting={a.acceptingApplications} /></td>
                  <td className="td num whitespace-nowrap">
                    {a.applications}
                    {a.newApplications > 0 && <span className="ml-1.5 rounded-full bg-navy-deep px-1.5 text-[12px] font-bold text-white" title={t('New')}>{a.newApplications} {t('new')}</span>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>
    </Page>
  );
}
