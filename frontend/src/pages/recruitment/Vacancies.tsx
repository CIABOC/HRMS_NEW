import { useQuery } from '@tanstack/react-query';
import { Mail, RefreshCw, Trash2, TriangleAlert } from 'lucide-react';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api, type SyncResult, type Vacancy, type VacancyCause, type VacancySettings, type VacancyStatus } from '../../api';
import { useI18n } from '../../i18n';
import { showDate, showTime, useCan, useSave } from '../../lib';
import { Badge, Button, CheckField, Empty, Loading, Page, SelectField, Tabs, TextField, useToast } from '../../ui';

const statusTone: Record<VacancyStatus, 'grey' | 'blue' | 'amber' | 'green' | 'red' | 'gold'> = {
  FORECAST: 'blue', OPEN: 'red', ADVERTISED: 'gold', FILLED: 'green', FROZEN: 'grey', CANCELLED: 'grey',
};
export const vacancyStatusLabel: Record<VacancyStatus, string> = {
  FORECAST: 'Forecast', OPEN: 'Open', ADVERTISED: 'Advertised', FILLED: 'Filled', FROZEN: 'Frozen', CANCELLED: 'Cancelled',
};
export const VacancyBadge = ({ status }: { status: VacancyStatus }) => {
  const { t } = useI18n();
  return <Badge tone={statusTone[status]}>{t(vacancyStatusLabel[status])}</Badge>;
};
export const causeLabel: Record<VacancyCause, string> = {
  RETIREMENT: 'Retirement', RESIGNATION: 'Resignation', END_OF_CONTRACT: 'End of contract', END_OF_SECONDMENT: 'End of secondment',
  END_OF_SERVICE_PERIOD: 'End of service period', TERMINATION: 'Termination', DEATH: 'Death', TRANSFER: 'Transfer out',
  PROMOTION: 'Promotion out', CADRE_INCREASE: 'Cadre increase', NEW_POST: 'New post', OTHER: 'Other',
};

/** "in 45 days", "today", "12 days ago" */
export const whenText = (days: number, t: (s: string) => string) =>
  days === 0 ? t('today') : days > 0 ? `${t('in')} ${days} ${t(days === 1 ? 'day' : 'days')}` : `${-days} ${t(-days === 1 ? 'day' : 'days')} ${t('ago')}`;

type Tab = 'live' | 'advertised' | 'closed' | 'all' | 'settings';
const inTab = (v: Vacancy, tab: Tab) =>
  tab === 'all' ? true
    : tab === 'live' ? v.status === 'FORECAST' || v.status === 'OPEN'
      : tab === 'advertised' ? v.status === 'ADVERTISED'
        : v.status === 'FILLED' || v.status === 'FROZEN' || v.status === 'CANCELLED';

export default function Vacancies() {
  const { t } = useI18n();
  const can = useCan();
  const toast = useToast();
  const [params, setParams] = useSearchParams();
  const tab = (params.get('tab') as Tab) || 'live';
  const setTab = (k: Tab) => setParams(k === 'live' ? {} : { tab: k }, { replace: true });
  const list = useQuery({ queryKey: ['vacancies'], queryFn: () => api.get<Vacancy[]>('/vacancies') });
  const refresh = useSave(() => api.post<SyncResult>('/vacancies/refresh'), null, (r) => {
    const parts = [[r.created, 'new'], [r.changed, 'changed'], [r.filled, 'filled'], [r.cancelled, 'cancelled'], [r.alerts, 'alerts sent']]
      .filter(([n]) => (n as number) > 0).map(([n, w]) => `${n} ${t(w as string)}`);
    toast.ok(parts.length ? `${t('Register updated')}: ${parts.join(', ')}.` : t('The register was already up to date.'));
  });
  const all = list.data ?? [];
  const rows = all.filter((v) => inTab(v, tab)).sort((a, b) => a.expectedDate.localeCompare(b.expectedDate));
  const count = (k: Tab) => all.filter((v) => inTab(v, k)).length;
  return (
    <Page title={t('Vacancies')} actions={<>
      {(can('RECRUITMENT_MANAGE') || can('VACANCY_CONFIGURE')) && (
        <Button onClick={() => refresh.mutate(undefined)} disabled={refresh.isPending}><RefreshCw className={`size-4 ${refresh.isPending ? 'animate-spin' : ''}`} /> {t('Check now')}</Button>
      )}
    </>}>
      <p className="max-w-3xl text-ink-2">
        {t('The register is kept by the system from the posting records. A vacancy appears as soon as a post is known to become unfilled: a recorded leaving date, an approaching retirement, or a new post from a cadre increase. Alerts go out before the date, and the vacancy is closed automatically when a successor is posted.')}
      </p>
      <Tabs tabs={[
        ['live', `${t('Open and forecast')} (${count('live')})`], ['advertised', `${t('Advertised')} (${count('advertised')})`],
        ['closed', `${t('Filled and closed')} (${count('closed')})`], ['all', t('All')], ['settings', t('Alert settings')],
      ]} value={tab} onChange={setTab} />
      {tab === 'settings' ? <Settings /> : (
        <div className="card overflow-x-auto">
          {list.isPending ? <Loading /> : list.isError ? <Empty>{list.error.message}</Empty> : rows.length === 0 ? (
            <Empty>{tab === 'live' ? t('No post is expected to become vacant within the look-ahead period.') : t('Nothing here.')}</Empty>
          ) : (
            <table className="w-full">
              <thead><tr>
                <th className="th">{t('Vacancy no.')}</th><th className="th">{t('Post')}</th><th className="th">{t('Designation')}</th>
                <th className="th">{t('Reason')}</th><th className="th">{t('Vacant from')}</th><th className="th">{t('Status')}</th>
                <th className="th">{t('Scheme of recruitment')}</th><th className="th">{t('Advert')}</th>
              </tr></thead>
              <tbody>
                {rows.map((v) => (
                  <tr key={v.id} className="hover:bg-canvas">
                    <td className="td whitespace-nowrap"><Link className="link" to={`/vacancies/${v.id}`}>{v.vacancyNo}</Link></td>
                    <td className="td"><b>{v.postNo}</b> <span className="block text-[12.5px] text-ink-2">{v.unit}</span></td>
                    <td className="td">{v.designation}{v.grade && <span className="block text-[12.5px] text-ink-2">{v.grade}</span>}</td>
                    <td className="td">{t(causeLabel[v.cause])}{v.leavingEmployee && <span className="block text-[12.5px] text-ink-2">{v.leavingEmployee}</span>}</td>
                    <td className="td whitespace-nowrap">
                      {showDate(v.expectedDate)}{v.projected && <span className="text-ink-2" title={t('Worked out from the date of birth; no leaving date is recorded yet')}> *</span>}
                      {v.status !== 'FILLED' && v.status !== 'CANCELLED' && (
                        <span className={`block text-[12.5px] ${v.daysToGo <= 30 ? 'font-semibold text-red-ink' : 'text-ink-2'}`}>{whenText(v.daysToGo, t)}</span>
                      )}
                    </td>
                    <td className="td"><VacancyBadge status={v.status} /></td>
                    <td className="td">{v.sorNo ? <Link className="link" to={`/recruitment/schemes/${v.sorId}`}>{v.sorNo}</Link> : <span className="text-amber-ink">{t('None approved')}</span>}</td>
                    <td className="td whitespace-nowrap">{v.advertNo ? <Link className="link" to={`/recruitment/${v.advertId}`}>{v.advertNo}</Link> : '–'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
          {rows.some((v) => v.projected) && <p className="border-t border-rule px-4 py-2 text-[12.5px] text-ink-2">* {t('Retirement date worked out from the date of birth; no leaving date is recorded yet.')}</p>}
        </div>
      )}
    </Page>
  );
}

function Settings() {
  const can = useCan();
  const edit = can('VACANCY_CONFIGURE');
  const settings = useQuery({ queryKey: ['vacancy-settings'], queryFn: () => api.get<VacancySettings>('/vacancies/settings') });
  if (settings.isPending) return <Loading />;
  if (settings.isError) return <Empty>{settings.error.message}</Empty>;
  return <SettingsForm key={settings.data.updatedAt} s={settings.data} edit={edit} />;
}

function SettingsForm({ s, edit }: { s: VacancySettings; edit: boolean }) {
  const { t } = useI18n();
  const [f, setF] = useState({ leadDays: s.leadDays.join(', '), retirementAge: String(s.retirementAge), horizonDays: String(s.horizonDays), emailEnabled: s.emailEnabled });
  const [who, setWho] = useState({ kind: 'ROLE' as 'ROLE' | 'USER', value: '' });
  const save = useSave(() => api.put('/vacancies/settings', {
    leadDays: f.leadDays.split(/[,\s]+/).filter(Boolean).map(Number), retirementAge: Number(f.retirementAge),
    horizonDays: Number(f.horizonDays), emailEnabled: f.emailEnabled,
  }), 'Alert settings saved.');
  const add = useSave(() => api.post('/vacancies/settings/recipients', who), 'Recipient added.', () => setWho({ ...who, value: '' }));
  const remove = useSave((id: number) => api.del('/vacancies/settings/recipients/' + id), 'Recipient removed.');
  const choices = who.kind === 'ROLE' ? s.roleChoices : s.userChoices;
  const taken = new Set(s.recipients.filter((r) => r.kind === who.kind).map((r) => r.value.toUpperCase()));
  return (
    <div className="grid items-start gap-4 lg:grid-cols-2">
      <form className="card space-y-4 p-5" onSubmit={(e) => { e.preventDefault(); save.mutate(undefined); }}>
        <h2 className="text-lg font-bold">{t('When alerts are sent')}</h2>
        <fieldset disabled={!edit} className="space-y-4">
          <TextField label={t('Days before the vacancy date')} required value={f.leadDays} onChange={(e) => setF({ ...f, leadDays: e.target.value })}
            hint={t('Separate with commas, for example 90, 60, 30. One alert is sent at each of these points; 0 means on the day.')} />
          <div className="grid gap-4 sm:grid-cols-2">
            <TextField label={t('Retirement age')} type="number" min={50} max={70} required value={f.retirementAge} onChange={(e) => setF({ ...f, retirementAge: e.target.value })}
              hint={t('Used to forecast retirements from the date of birth')} />
            <TextField label={t('Look ahead (days)')} type="number" min={30} max={1095} required value={f.horizonDays} onChange={(e) => setF({ ...f, horizonDays: e.target.value })}
              hint={t('How far ahead retirements are put on the register')} />
          </div>
          <CheckField label={t('Also send alerts to official email addresses')} checked={f.emailEnabled} onChange={(e) => setF({ ...f, emailEnabled: e.target.checked })} />
        </fieldset>
        {f.emailEnabled && !s.mailServerReady && (
          <p className="flex gap-2 rounded-lg bg-amber-tint px-3 py-2 text-amber-ink"><TriangleAlert className="mt-0.5 size-4 shrink-0" />
            {t('The mail server is not set up yet, so emails are recorded as "not sent: mail server not configured". The system administrator sets it in the server settings (HRMS_MAIL_HOST, HRMS_MAIL_FROM).')}</p>
        )}
        {s.mailServerReady && <p className="flex items-center gap-2 text-green-ink"><Mail className="size-4" /> {t('The mail server is set up.')}</p>}
        <p className="text-[12.5px] text-ink-2">{t('Last changed by')} {s.updatedBy}, {showTime(s.updatedAt)}</p>
        {edit && <div className="flex justify-end"><Button type="submit" look="primary" disabled={save.isPending}>{t('Save settings')}</Button></div>}
      </form>
      <section className="card space-y-4 p-5">
        <h2 className="text-lg font-bold">{t('Who receives alerts')}</h2>
        <p className="text-ink-2">{t('Each person gets a notification in the HRMS and, when email is on, an email to their official address.')}</p>
        {s.recipients.length === 0 ? <p className="text-amber-ink">{t('Nobody receives alerts. Add at least one role or person.')}</p> : (
          <ul className="divide-y divide-rule rounded-lg border border-rule">
            {s.recipients.map((r) => {
              const noEmail = r.users.filter((u) => !u.hasEmail), noAccess = r.users.filter((u) => !u.canOpenVacancies);
              return (
                <li key={r.id} className="flex items-start gap-3 px-3 py-2.5">
                  <div className="min-w-0 flex-1">
                    <p><Badge tone={r.kind === 'ROLE' ? 'blue' : 'grey'}>{t(r.kind === 'ROLE' ? 'Role' : 'Person')}</Badge> <b>{r.label}</b></p>
                    <p className="text-[12.5px] text-ink-2">
                      {r.users.length === 0 ? t('No active user at present') : r.users.map((u) => u.displayName).join(', ')}
                    </p>
                    {noEmail.length > 0 && <p className="text-[12.5px] text-amber-ink">{t('No official email')}: {noEmail.map((u) => u.displayName).join(', ')}</p>}
                    {noAccess.length > 0 && <p className="text-[12.5px] text-amber-ink">{t('Cannot open the vacancy register')}: {noAccess.map((u) => u.displayName).join(', ')}</p>}
                  </div>
                  {edit && <button type="button" onClick={() => remove.mutate(r.id)} aria-label={`${t('Remove')} ${r.label}`} className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button>}
                </li>
              );
            })}
          </ul>
        )}
        {edit && (
          <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); add.mutate(undefined); }}>
            <SelectField label={t('Add')} value={who.kind} onChange={(e) => setWho({ kind: e.target.value as 'ROLE' | 'USER', value: '' })}>
              <option value="ROLE">{t('Role')}</option><option value="USER">{t('Person')}</option>
            </SelectField>
            <SelectField label={who.kind === 'ROLE' ? t('Role') : t('Person')} wrap="min-w-56 flex-1" required value={who.value} onChange={(e) => setWho({ ...who, value: e.target.value })}>
              <option value="" disabled>{t('Choose')}</option>
              {choices.filter((c) => !taken.has(c.value.toUpperCase())).map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
            </SelectField>
            <Button type="submit" disabled={add.isPending || !who.value}>{t('Add')}</Button>
          </form>
        )}
      </section>
    </div>
  );
}
