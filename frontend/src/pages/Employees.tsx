import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, type Employee, type Occupancy } from '../api';
import { useI18n } from '../i18n';
import { useCan, useSave, words } from '../lib';
import { Badge, Button, CheckField, Dialog, Empty, FormDialog, Loading, Page, TextField } from '../ui';
import { period } from './org/drawers';

export default function Employees() {
  const { t } = useI18n();
  const can = useCan();
  const list = useQuery({ queryKey: ['employees'], queryFn: () => api.get<Employee[]>('/employees') });
  const [text, setText] = useState('');
  const [edit, setEdit] = useState<Employee | 'new' | null>(null);
  const [history, setHistory] = useState<Employee | null>(null);
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>{list.error.message}</Empty>;
  const q = text.trim().toLowerCase();
  const rows = list.data.filter((e) => !q || (e.employeeNo + ' ' + e.fullName + ' ' + e.nameWithInitials + ' ' + (e.currentPostNo ?? '')).toLowerCase().includes(q));
  return (
    <Page title={t('Employees')} actions={can('ESTABLISHMENT_EDIT') && <Button look="primary" onClick={() => setEdit('new')}><Plus className="size-4" /> {t('Add')}</Button>}>
      <p className="text-ink-2">A short register for recording who holds each post. Each employee's full details and documents are in their personal file.</p>
      <input type="search" aria-label={t('Search')} placeholder="Number, name or post" className="input !w-72" value={text} onChange={(e) => setText(e.target.value)} />
      <div className="card overflow-x-auto">
        {rows.length === 0 ? <Empty>{list.data.length === 0 ? 'No employees registered yet.' : 'No employee matches.'}</Empty> : (
          <table className="w-full">
            <thead><tr><th className="th">Number</th><th className="th">{t('Name')}</th><th className="th">Full name</th><th className="th">{t('Post')}</th><th className="th">{t('Status')}</th><th className="th"><span className="sr-only">Actions</span></th></tr></thead>
            <tbody>{rows.map((e) => (
              <tr key={e.id} className="hover:bg-canvas"><td className="td whitespace-nowrap">{e.employeeNo}</td><td className="td"><button className="link text-left" onClick={() => setHistory(e)}>{e.nameWithInitials}</button>{e.personId && can('PERSON_VIEW') && <Link to={`/people/${e.personId}`} className="link ml-2 text-[12.5px]">Personal file</Link>}</td><td className="td">{e.fullName}</td><td className="td whitespace-nowrap">{e.currentPostNo ?? <span className="text-ink-2">None</span>}</td>
                <td className="td">{e.active ? <Badge tone="green">{t('Active')}</Badge> : <Badge tone="grey">Inactive</Badge>}</td><td className="td num">{can('ESTABLISHMENT_EDIT') && <Button look="quiet" className="!py-0" onClick={() => setEdit(e)}>{t('Edit')}</Button>}</td></tr>
            ))}</tbody>
          </table>
        )}
      </div>
      {edit && <EmployeeForm employee={edit === 'new' ? undefined : edit} onClose={() => setEdit(null)} />}
      {history && <Postings employee={history} onClose={() => setHistory(null)} />}
    </Page>
  );
}

function EmployeeForm({ employee, onClose }: { employee?: Employee; onClose: () => void }) {
  const { t } = useI18n();
  const [f, setF] = useState({ employeeNo: employee?.employeeNo ?? '', fullName: employee?.fullName ?? '', nameWithInitials: employee?.nameWithInitials ?? '', active: employee?.active ?? true });
  const save = useSave(() => (employee ? api.put('/employees/' + employee.id, f) : api.post('/employees', f)), 'Employee saved.', onClose);
  return (
    <FormDialog title={employee ? `${t('Edit')}: ${employee.employeeNo}` : 'New employee'} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <TextField label="Employee number" required maxLength={30} value={f.employeeNo} onChange={(e) => setF({ ...f, employeeNo: e.target.value })} />
      <TextField label="Full name" required maxLength={250} value={f.fullName} onChange={(e) => setF({ ...f, fullName: e.target.value })} />
      <TextField label="Name with initials" required maxLength={200} value={f.nameWithInitials} onChange={(e) => setF({ ...f, nameWithInitials: e.target.value })} />
      {employee && <CheckField label={t('Active')} checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />}
    </FormDialog>
  );
}

function Postings({ employee, onClose }: { employee: Employee; onClose: () => void }) {
  const list = useQuery({ queryKey: ['postings', employee.id], queryFn: () => api.get<Occupancy[]>(`/employees/${employee.id}/postings`) });
  return (
    <Dialog side title={`${employee.nameWithInitials} · ${employee.employeeNo}`} onClose={onClose}>
      <h3 className="mb-2 font-bold">Postings</h3>
      <ol className="space-y-3">
        {list.data?.map((o) => (
          <li key={o.id} className="border-l-2 border-gold-pill pl-3"><p className="font-semibold">{words(o.movement)}: {o.postNo}</p><p>{period(o.from, o.lastDay, false)}{o.endReason && `, ended by ${words(o.endReason).toLowerCase()}`}</p><p className="text-ink-2">{o.authority}{o.referenceNo && `, ${o.referenceNo}`}</p></li>
        ))}
        {list.data?.length === 0 && <li className="text-ink-2">No posting recorded.</li>}
      </ol>
    </Dialog>
  );
}
