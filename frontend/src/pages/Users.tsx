import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useState } from 'react';
import { api, type Employee, type RoleRow, type UserRow } from '../api';
import { useI18n } from '../i18n';
import { showTime, useSave, words } from '../lib';
import { Badge, Button, CheckField, Empty, FormDialog, Loading, Page, SelectField, TextField } from '../ui';

export default function Users() {
  const { t } = useI18n();
  const users = useQuery({ queryKey: ['users'], queryFn: () => api.get<UserRow[]>('/users') });
  const roles = useQuery({ queryKey: ['roles'], queryFn: () => api.get<RoleRow[]>('/users/roles') });
  const [edit, setEdit] = useState<UserRow | 'new' | null>(null);
  if (users.isPending || roles.isPending) return <Loading />;
  if (users.isError || roles.isError) return <Empty>The users could not be loaded.</Empty>;
  const name = new Map(roles.data.map((r) => [r.code, r.name]));
  return (
    <Page title={t('Users')} actions={<Button look="primary" onClick={() => setEdit('new')}><Plus className="size-4" /> {t('Add')}</Button>}>
      <div className="card overflow-x-auto">
        <table className="w-full">
          <thead><tr><th className="th">{t('Username')}</th><th className="th">{t('Name')}</th><th className="th">Roles</th><th className="th">{t('Status')}</th><th className="th">Last sign-in</th><th className="th"><span className="sr-only">Actions</span></th></tr></thead>
          <tbody>{users.data.map((u) => (
            <tr key={u.id} className="hover:bg-canvas"><td className="td font-semibold">{u.username}</td><td className="td">{u.displayName}</td><td className="td">{u.roles.map((r) => name.get(r)).join(', ')}</td>
              <td className="td">{!u.active ? <Badge tone="grey">Inactive</Badge> : u.locked ? <Badge tone="red">Locked</Badge> : <Badge tone="green">{t('Active')}</Badge>}</td><td className="td whitespace-nowrap">{showTime(u.lastLoginAt)}</td><td className="td num"><Button look="quiet" className="!py-0" onClick={() => setEdit(u)}>{t('Edit')}</Button></td></tr>
          ))}</tbody>
        </table>
      </div>
      {edit && <UserForm user={edit === 'new' ? undefined : edit} roles={roles.data} onClose={() => setEdit(null)} />}
    </Page>
  );
}

function UserForm({ user, roles, onClose }: { user?: UserRow; roles: RoleRow[]; onClose: () => void }) {
  const { t } = useI18n();
  const employees = useQuery({ queryKey: ['employees'], queryFn: () => api.get<Employee[]>('/employees') });
  const [f, setF] = useState({ username: user?.username ?? '', displayName: user?.displayName ?? '', password: '', active: user?.active ?? true, roles: user?.roles ?? [],
    employeeId: user?.employeeId ?? null as number | null, email: user?.email ?? '' });
  const save = useSave(async () => {
    const saved = user
      ? await api.put<UserRow>('/users/' + user.id, { displayName: f.displayName, active: f.active, roles: f.roles, newPassword: f.password || null, email: f.email || null })
      : await api.post<UserRow>('/users', { username: f.username, displayName: f.displayName, password: f.password, roles: f.roles, email: f.email || null });
    const id = user?.id ?? saved?.id;
    if (id && f.employeeId !== (user?.employeeId ?? null)) await api.put('/users/' + id + '/employee', { employeeId: f.employeeId });
  }, 'User saved.', onClose);
  return (
    <FormDialog title={user ? `${t('Edit')}: ${user.username}` : 'New user'} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending || f.roles.length === 0}>
      {!user && <TextField label={t('Username')} required maxLength={80} autoComplete="off" value={f.username} onChange={(e) => setF({ ...f, username: e.target.value })} />}
      <TextField label={t('Name')} required maxLength={160} value={f.displayName} onChange={(e) => setF({ ...f, displayName: e.target.value })} />
      <TextField label="Official email" type="email" maxLength={254} autoComplete="off" hint="Used for alerts, such as vacancy alerts. Leave empty if the user has none."
        value={f.email} onChange={(e) => setF({ ...f, email: e.target.value })} />
      <TextField label={user ? 'Set a new password' : t('Password')} type="password" autoComplete="new-password" required={!user} minLength={10} hint={user ? 'Leave empty to keep the current one. Setting it also unlocks the account.' : 'At least 10 characters'} value={f.password} onChange={(e) => setF({ ...f, password: e.target.value })} />
      <SelectField label="Employee record" hint="Links the account to the employee, so they can agree goals, evaluate themselves and acknowledge their own appraisal."
        value={f.employeeId ?? ''} onChange={(e) => setF({ ...f, employeeId: e.target.value ? Number(e.target.value) : null })}>
        <option value="">None</option>
        {(employees.data ?? []).filter((e) => e.active || e.id === f.employeeId).map((e) => <option key={e.id} value={e.id}>{e.employeeNo} {e.nameWithInitials}</option>)}
      </SelectField>
      <fieldset className="space-y-2">
        <legend className="mb-1 font-semibold">Roles</legend>
        {roles.map((r) => (
          <div key={r.code}>
            <CheckField label={r.name} checked={f.roles.includes(r.code)} onChange={(e) => setF({ ...f, roles: e.target.checked ? [...f.roles, r.code] : f.roles.filter((x) => x !== r.code) })} />
            <p className="pl-6 text-[12.5px] text-ink-2">{r.permissions.map(words).join(', ')}</p>
          </div>
        ))}
      </fieldset>
      {user && <CheckField label={`${t('Active')}: can sign in`} checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />}
    </FormDialog>
  );
}
