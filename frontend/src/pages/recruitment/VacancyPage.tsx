import { useQuery } from '@tanstack/react-query';
import { Bell, Megaphone, RotateCw } from 'lucide-react';
import type { ReactNode } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { api, type AlertDelivery, type DeliveryStatus, type VacancyDetail } from '../../api';
import { useI18n } from '../../i18n';
import { showDate, showTime, useCan, useSave } from '../../lib';
import { Badge, Button, Empty, Facts, Loading, Page } from '../../ui';
import { AdvertBadge } from './Recruitment';
import { causeLabel, VacancyBadge, whenText } from './Vacancies';

const deliveryTone: Record<DeliveryStatus, 'grey' | 'blue' | 'amber' | 'green' | 'red'> = {
  PENDING: 'blue', SENT: 'green', FAILED: 'red', NO_ADDRESS: 'amber', NOT_CONFIGURED: 'amber', CANCELLED: 'grey',
};
const deliveryLabel: Record<DeliveryStatus, string> = {
  PENDING: 'Waiting to send', SENT: 'Sent', FAILED: 'Failed', NO_ADDRESS: 'No official email', NOT_CONFIGURED: 'Mail server not set up', CANCELLED: 'Not needed any more',
};

export default function VacancyPage() {
  const { id } = useParams();
  const { t } = useI18n();
  const can = useCan();
  const navigate = useNavigate();
  const detail = useQuery({ queryKey: ['vacancy', id], queryFn: () => api.get<VacancyDetail>('/vacancies/' + id) });
  const retry = useSave((d: number) => api.post(`/vacancies/deliveries/${d}/retry`), 'The email will be sent again shortly.');
  if (detail.isPending) return <Loading />;
  if (detail.isError) return <Empty>{detail.error.message}</Empty>;
  const { vacancy: v, alerts } = detail.data;
  const live = v.status === 'FORECAST' || v.status === 'OPEN';
  const advertise = () => navigate(`/recruitment/new?designation=${v.designationId}${v.gradeId ? `&grade=${v.gradeId}` : ''}&post=${v.postId}`);
  return (
    <Page title={`${v.vacancyNo}: ${v.postNo}`} actions={<>
      <Link to="/vacancies" className="link mr-2">{t('All vacancies')}</Link>
      {live && can('RECRUITMENT_MANAGE') && !v.advertId && !v.projected && (
        v.sorId
          ? <Button look="primary" onClick={advertise}><Megaphone className="size-4" /> {t('Prepare a job advert')}</Button>
          : <Button onClick={() => navigate(`/recruitment/schemes?new=1&designation=${v.designationId}${v.gradeId ? `&grade=${v.gradeId}` : ''}`)}>{t('Record the scheme of recruitment')}</Button>
      )}
    </>}>
      {live && !v.sorId && (
        <p className="rounded-lg bg-amber-tint px-4 py-2.5 text-amber-ink">
          {t('There is no approved scheme of recruitment for this designation. It must be recorded and approved before the post can be advertised.')}
        </p>
      )}
      {live && v.projected && (
        <p className="rounded-lg bg-navy-tint px-4 py-2.5 text-navy-deep">
          {t('This retirement is forecast from the date of birth. To advertise the post, first record the leaving date on the holder\'s posting; the vacancy then uses the recorded date.')}
        </p>
      )}
      <div className="grid items-start gap-4 lg:grid-cols-[1fr_380px]">
        <section className="card space-y-4 p-5">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div><h2 className="text-lg font-bold">{v.designation}{v.grade ? `, ${v.grade}` : ''}</h2><p className="text-ink-2">{v.postNo} · {v.unit}</p></div>
            <VacancyBadge status={v.status} />
          </div>
          {live && (
            <p className="text-3xl font-bold tracking-tight">{showDate(v.expectedDate)} <span className={`text-base font-semibold ${v.daysToGo <= 30 ? 'text-red-ink' : 'text-ink-2'}`}>{whenText(v.daysToGo, t)}</span></p>
          )}
          <Facts rows={[
            [t('Reason'), t(causeLabel[v.cause])],
            [t('Leaving'), v.leavingEmployee],
            [t('Vacant from'), <>{showDate(v.expectedDate)}{v.projected && <span className="text-ink-2"> ({t('worked out from the date of birth; no leaving date is recorded yet')})</span>}</>],
            [t('Scheme of recruitment'), v.sorNo && <Link className="link" to={`/recruitment/schemes/${v.sorId}`}>{v.sorNo}: {v.sorTitle}</Link>],
            [t('Advert'), v.advertNo && <span className="inline-flex flex-wrap items-center gap-2"><Link className="link" to={`/recruitment/${v.advertId}`}>{v.advertNo}</Link>{v.advertStatus && <AdvertBadge status={v.advertStatus} />}</span>],
            [t('Applications'), v.advertId ? String(v.applications) : null],
            [t('Filled'), v.filledOn && `${showDate(v.filledOn)}${v.filledBy ? `, ${v.filledBy}` : ''}`],
            [t('Closed'), v.status === 'CANCELLED' ? v.closedReason : null],
          ].filter(([, x]) => x) as [string, ReactNode][]} />
        </section>
        <section className="card space-y-3 p-5">
          <h3 className="font-semibold">{t('How this record is kept')}</h3>
          <p className="text-ink-2">{t('The system created this vacancy from the posting records and keeps it up to date. It cannot be deleted.')}</p>
          <Facts rows={[[t('Recorded'), showTime(v.createdAt)], [t('Last updated'), showTime(v.updatedAt)]]} />
          {v.status === 'FILLED' && <p className="text-green-ink">{t('A successor is posted. No further alerts are sent.')}</p>}
        </section>
      </div>
      <section className="card">
        <h3 className="flex items-center gap-2 border-b border-rule px-5 py-3 font-semibold"><Bell className="size-4" /> {t('Alerts sent')} ({alerts.length})</h3>
        {alerts.length === 0 ? <Empty>{live ? t('No alert yet. Alerts are sent when the vacancy date is within the lead times in the alert settings.') : t('No alerts were sent.')}</Empty> : (
          <ul className="divide-y divide-rule">
            {alerts.map((a) => (
              <li key={a.id} className="space-y-2 px-5 py-3">
                <p><b>{a.title}</b> <span className="text-ink-2">· {showTime(a.raisedAt)} · {a.leadDays === 0 ? t('on the day') : `${a.leadDays} ${t('days before')}`}</span></p>
                <div className="overflow-x-auto">
                  <table className="w-full">
                    <thead><tr><th className="th">{t('Recipient')}</th><th className="th">{t('Channel')}</th><th className="th">{t('Status')}</th><th className="th">{t('Sent')}</th><th className="th">{t('Read')}</th><th className="th" /></tr></thead>
                    <tbody>{a.deliveries.map((d) => <DeliveryRow key={d.id} d={d} onRetry={can('VACANCY_CONFIGURE') ? () => retry.mutate(d.id) : undefined} busy={retry.isPending} />)}</tbody>
                  </table>
                </div>
              </li>
            ))}
          </ul>
        )}
      </section>
    </Page>
  );
}

function DeliveryRow({ d, onRetry, busy }: { d: AlertDelivery; onRetry?: () => void; busy: boolean }) {
  const { t } = useI18n();
  return (
    <tr>
      <td className="td">{d.username}{d.address && <span className="block text-[12.5px] text-ink-2">{d.address}</span>}</td>
      <td className="td">{d.channel === 'EMAIL' ? t('Email') : t('In the HRMS')}</td>
      <td className="td">
        <Badge tone={deliveryTone[d.status]}>{t(deliveryLabel[d.status])}</Badge>
        {d.attempts > 1 && <span className="ml-1 text-[12.5px] text-ink-2">{d.attempts} {t('attempts')}</span>}
        {d.lastError && d.status !== 'SENT' && <span className="block text-[12.5px] text-red-ink">{d.lastError}</span>}
      </td>
      <td className="td whitespace-nowrap">{d.sentAt ? showTime(d.sentAt) : '–'}</td>
      <td className="td whitespace-nowrap">{d.channel === 'IN_APP' ? (d.readAt ? showTime(d.readAt) : t('Not yet')) : '–'}</td>
      <td className="td text-right">
        {onRetry && d.channel === 'EMAIL' && (d.status === 'FAILED' || d.status === 'NOT_CONFIGURED' || d.status === 'NO_ADDRESS') && (
          <Button onClick={onRetry} disabled={busy}><RotateCw className="size-4" /> {t('Send again')}</Button>
        )}
      </td>
    </tr>
  );
}
