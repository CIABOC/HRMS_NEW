import { useQuery } from '@tanstack/react-query';
import { ExternalLink } from 'lucide-react';
import { useState } from 'react';
import { api, type Employee, type LimitRow, type LoginRow, type SsoInfo, type UserRow } from '../api';
import { useI18n } from '../i18n';
import { byId, showDate, showTime, today, useSave, useSnapshot, words } from '../lib';
import { AreaField, Badge, Button, DateInput, Dialog, Empty, Facts, Field, FormDialog, Loading, Page, SelectField, Tabs, TextField } from '../ui';

/**
 * People and access. Accounts, passwords, roles and permissions are managed in the CIABOC SSO; the HRMS shows what the SSO
 * gave at each person's last sign-in, and keeps its own business: the employee record, the email for alerts, and the units
 * a person's work is limited to (SRS 3.4.4).
 */
export default function Users() {
  const { t } = useI18n();
  const [tab, setTab] = useState<'people' | 'sso'>('people');
  return (
    <Page title={t('People and access')}>
      <p className="card border-l-4 border-l-gold px-4 py-3 text-ink-2">
        Accounts, passwords, roles and permissions are managed in the <b className="text-ink">CIABOC SSO</b>. People appear here after their first
        sign-in, and a change made in the SSO takes effect at their next sign-in. Here you link people to their employee records, set their
        email for alerts, and limit their work to organizational units.
      </p>
      <Tabs tabs={[['people', 'People'], ['sso', 'Permissions for the SSO']]} value={tab} onChange={setTab} />
      {tab === 'people' ? <People /> : <SsoPermissions />}
    </Page>
  );
}

function People() {
  const { t } = useI18n();
  const users = useQuery({ queryKey: ['users'], queryFn: () => api.get<UserRow[]>('/users') });
  const units = byId(useSnapshot(today()).data?.units);
  const [open, setOpen] = useState<number | null>(null);
  const [filter, setFilter] = useState('');
  if (users.isPending) return <Loading />;
  if (users.isError) return <Empty>The people could not be loaded.</Empty>;
  const f = filter.trim().toLowerCase();
  const list = users.data.filter((u) => !f || [u.username, u.displayName, u.roleName ?? '', u.email ?? ''].some((s) => s.toLowerCase().includes(f)));
  const selected = users.data.find((u) => u.id === open);
  return (
    <>
      <TextField label="Find" wrap="max-w-sm" placeholder="Name, username, role or email" value={filter} onChange={(e) => setFilter(e.target.value)} />
      <div className="card overflow-x-auto">
        <table className="w-full">
          <thead><tr>
            <th className="th">{t('Name')}</th><th className="th">Role (from the SSO)</th><th className="th">Limited to</th><th className="th">Official email</th>
            <th className="th">Last sign-in</th><th className="th"><span className="sr-only">Actions</span></th>
          </tr></thead>
          <tbody>{list.map((u) => (
            <tr key={u.id} className="hover:bg-canvas">
              <td className="td"><span className="font-semibold">{u.displayName}</span><span className="block text-[12.5px] text-ink-2">{u.username}</span></td>
              <td className="td">{u.roleName ?? <span className="text-ink-2">None</span>}
                {!u.linkedToSso && <span className="ml-2"><Badge tone="amber">Not signed in yet</Badge></span>}</td>
              <td className="td">{u.limitedTo.length === 0 ? <span className="text-ink-2">Whole Commission</span> : u.limitedTo.map((id) => units.get(id)?.nameEn ?? `#${id}`).join(', ')}</td>
              <td className="td">{u.email ?? <span className="text-ink-2">None</span>}</td>
              <td className="td whitespace-nowrap">{showTime(u.lastLoginAt)}</td>
              <td className="td num"><Button look="quiet" className="!py-0" onClick={() => setOpen(u.id)}>Manage</Button></td>
            </tr>
          ))}</tbody>
        </table>
        {list.length === 0 && <Empty>No one matches.</Empty>}
      </div>
      {selected && <Person user={selected} onClose={() => setOpen(null)} />}
    </>
  );
}

function Person({ user, onClose }: { user: UserRow; onClose: () => void }) {
  const [tab, setTab] = useState<'access' | 'limits' | 'logins'>('access');
  return (
    <Dialog title={user.displayName} onClose={onClose} wide>
      <div className="space-y-4">
        <Tabs tabs={[['access', 'Access and record'], ['limits', 'Unit limits'], ['logins', 'Sign-ins']]} value={tab} onChange={setTab} />
        {tab === 'access' && <Access user={user} />}
        {tab === 'limits' && <Limits user={user} />}
        {tab === 'logins' && <Logins user={user} />}
      </div>
    </Dialog>
  );
}

function Access({ user }: { user: UserRow }) {
  const employees = useQuery({ queryKey: ['employees'], queryFn: () => api.get<Employee[]>('/employees') });
  const [email, setEmail] = useState(user.email ?? '');
  const [employeeId, setEmployeeId] = useState<number | null>(user.employeeId);
  const saveEmail = useSave(() => api.put('/users/' + user.id + '/email', { email: email.trim() || null }), 'Email saved.');
  const link = useSave(() => api.put('/users/' + user.id + '/employee', { employeeId }), 'Employee record linked.');
  return (
    <div className="space-y-5">
      <Facts rows={[
        ['Username', user.username],
        ['Role', user.roleName ? `${user.roleName} (${user.roleCode})` : 'None'],
        ['Permissions', user.permissions.length === 0 ? 'None' : user.permissions.map(words).join(', ')],
        ['As of', user.accessCheckedAt ? `the sign-in of ${showTime(user.accessCheckedAt)}` : 'carried over from before the SSO; updated at the first sign-in'],
      ]} />
      <p className="text-[12.5px] text-ink-2">To change the role or the permissions, change them in the CIABOC SSO. They apply here at the person's next sign-in.</p>
      <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); saveEmail.mutate(undefined); }}>
        <TextField label="Official email" wrap="min-w-64 flex-1" type="email" maxLength={254} autoComplete="off" value={email} onChange={(e) => setEmail(e.target.value)}
          hint="For alerts, such as vacancy alerts. The SSO's address replaces it at each sign-in when the SSO has one." />
        <Button type="submit" disabled={saveEmail.isPending || email === (user.email ?? '')}>Save email</Button>
      </form>
      <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); link.mutate(undefined); }}>
        <SelectField label="Employee record" wrap="min-w-64 flex-1" value={employeeId ?? ''} onChange={(e) => setEmployeeId(e.target.value ? Number(e.target.value) : null)}
          hint="So they can agree goals, evaluate themselves and acknowledge their own appraisal.">
          <option value="">None</option>
          {(employees.data ?? []).filter((e) => e.active || e.id === employeeId).map((e) => <option key={e.id} value={e.id}>{e.employeeNo} {e.nameWithInitials}</option>)}
        </SelectField>
        <Button type="submit" disabled={link.isPending || employeeId === user.employeeId}>Link</Button>
      </form>
    </div>
  );
}

function Limits({ user }: { user: UserRow }) {
  const limits = useQuery({ queryKey: ['users', user.id, 'limits'], queryFn: () => api.get<LimitRow[]>(`/users/${user.id}/limits`) });
  const units = useSnapshot(today()).data?.units ?? [];
  const names = byId(units);
  const [f, setF] = useState({ unitId: '', from: today(), lastDay: '', reason: '' });
  const [ending, setEnding] = useState<LimitRow | null>(null);
  const add = useSave(() => api.post(`/users/${user.id}/limits`, { unitId: Number(f.unitId), from: f.from, lastDay: f.lastDay || null, reason: f.reason }),
    'Limit added.', () => setF({ unitId: '', from: today(), lastDay: '', reason: '' }));
  return (
    <div className="space-y-4">
      <p className="text-ink-2">
        A person limited to units holds the permissions that concern units, such as viewing and editing records, only for those units and the units
        below them. Their other permissions still cover the whole Commission. Without a limit, everything covers the whole Commission.
      </p>
      {limits.isPending ? <Loading /> : (limits.data ?? []).length === 0 ? <Empty>No limits: the whole Commission.</Empty> : (
        <ul className="divide-y divide-rule rounded-lg border border-rule">
          {limits.data!.map((l) => (
            <li key={l.id} className="flex flex-wrap items-start justify-between gap-2 px-3 py-2.5">
              <div className="min-w-0">
                <p className="font-semibold">{names.get(l.unitId)?.nameEn ?? `Unit #${l.unitId}`}{' '}
                  {l.current ? <Badge tone="green">In force</Badge> : l.ended ? <Badge tone="grey">Ended</Badge> : <Badge tone="blue">Starts later</Badge>}</p>
                <p className="text-[12.5px] text-ink-2">From {showDate(l.from)}{l.lastDay ? ` to ${showDate(l.lastDay)}` : ''} · {l.reason} · by {l.assignedBy}</p>
                {l.endReason && <p className="text-[12.5px] text-ink-2">Ended by {l.endedBy}: {l.endReason}</p>}
              </div>
              {!l.ended && <Button look="quiet" className="!py-0" onClick={() => setEnding(l)}>End</Button>}
            </li>
          ))}
        </ul>
      )}
      <form className="space-y-3 rounded-lg bg-canvas p-3" onSubmit={(e) => { e.preventDefault(); add.mutate(undefined); }}>
        <p className="font-semibold">Limit to a unit</p>
        <SelectField label="Unit" required value={f.unitId} onChange={(e) => setF({ ...f, unitId: e.target.value })}>
          <option value="">Choose</option>
          {units.filter((u) => u.active).map((u) => <option key={u.id} value={u.id}>{u.nameEn}</option>)}
        </SelectField>
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="From">{(id) => <DateInput id={id} required value={f.from} onChange={(e) => setF({ ...f, from: e.target.value })} />}</Field>
          <Field label="Last day" hint="Leave empty for until further notice.">{(id) => <DateInput id={id} value={f.lastDay} onChange={(e) => setF({ ...f, lastDay: e.target.value })} />}</Field>
        </div>
        <AreaField label="Reason" required maxLength={2000} rows={2} hint="For example, the appointment letter." value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} />
        <div className="flex justify-end"><Button type="submit" look="primary" disabled={add.isPending}>Add limit</Button></div>
      </form>
      {ending && <EndLimit user={user} limit={ending} onClose={() => setEnding(null)} />}
    </div>
  );
}

function EndLimit({ user, limit, onClose }: { user: UserRow; limit: LimitRow; onClose: () => void }) {
  const [f, setF] = useState({ lastDay: today(), reason: '' });
  const end = useSave(() => api.post(`/users/${user.id}/limits/${limit.id}/end`, f), 'Limit ended.', onClose);
  return (
    <FormDialog title="End the limit" onClose={onClose} onSubmit={() => end.mutate(undefined)} busy={end.isPending} action="End">
      <Field label="Last day in force">{(id) => <DateInput id={id} required value={f.lastDay} onChange={(e) => setF({ ...f, lastDay: e.target.value })} />}</Field>
      <AreaField label="Reason" required maxLength={2000} rows={2} value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} />
    </FormDialog>
  );
}

function Logins({ user }: { user: UserRow }) {
  const logins = useQuery({ queryKey: ['users', user.id, 'logins'], queryFn: () => api.get<LoginRow[]>(`/users/${user.id}/logins`) });
  if (logins.isPending) return <Loading />;
  if (!logins.data?.length) return <Empty>No sign-ins recorded.</Empty>;
  return (
    <table className="w-full">
      <thead><tr><th className="th">When</th><th className="th">What</th><th className="th">Address</th></tr></thead>
      <tbody>{logins.data.map((l, i) => (
        <tr key={i}><td className="td whitespace-nowrap">{showTime(l.at)}</td><td className="td">{l.summary}</td><td className="td">{l.ipAddress}</td></tr>
      ))}</tbody>
    </table>
  );
}

/** What the SSO administrator defines for the HRMS: its permissions, with their codes. */
function SsoPermissions() {
  const info = useQuery({ queryKey: ['users', 'permissions'], queryFn: () => api.get<SsoInfo>('/users/permissions') });
  if (info.isPending) return <Loading />;
  if (info.isError) return <Empty>The permissions could not be loaded.</Empty>;
  return (
    <div className="space-y-3">
      <p className="text-ink-2">
        Define these permissions for the HRMS (client <b className="text-ink">{info.data.clientId}</b>) in the{' '}
        <a href={info.data.url} target="_blank" rel="noreferrer" className="font-semibold text-navy-deep underline">CIABOC SSO <ExternalLink className="inline size-3.5" /></a>,
        and give them to roles there. Permissions marked "per unit" follow the unit limits set here.
      </p>
      <div className="card overflow-x-auto">
        <table className="w-full">
          <thead><tr><th className="th">Code in the SSO</th><th className="th">Area</th><th className="th">Kind</th><th className="th">Allows</th><th className="th">Scope</th></tr></thead>
          <tbody>{info.data.permissions.map((p) => (
            <tr key={p.code}>
              <td className="td font-mono text-[13px] whitespace-nowrap">{p.code}</td><td className="td">{p.module}</td><td className="td">{p.action}</td>
              <td className="td">{p.description}</td><td className="td">{p.unitScoped ? <Badge tone="blue">Per unit</Badge> : <span className="text-ink-2">Commission</span>}</td>
            </tr>
          ))}</tbody>
        </table>
      </div>
    </div>
  );
}
