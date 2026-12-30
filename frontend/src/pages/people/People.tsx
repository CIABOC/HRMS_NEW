import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, type PersonRole, type PersonSummary } from '../../api';
import { useI18n } from '../../i18n';
import { showDate, useCan } from '../../lib';
import { Badge, Empty, Loading, Page } from '../../ui';

export const roleLabel: Record<PersonRole, string> = {
  EMPLOYEE: 'Employee', FORMER_EMPLOYEE: 'Former employee', CANDIDATE: 'Candidate', DEPENDANT: 'Dependant',
};
const roleTone = { EMPLOYEE: 'blue', FORMER_EMPLOYEE: 'grey', CANDIDATE: 'gold', DEPENDANT: 'green' } as const;

export const RoleBadges = ({ roles }: { roles: PersonRole[] }) => (
  <span className="inline-flex flex-wrap gap-1">{roles.length ? roles.map((r) => <Badge key={r} tone={roleTone[r]}>{roleLabel[r]}</Badge>) : <Badge tone="grey">No current role</Badge>}</span>
);

export default function People() {
  const { t } = useI18n();
  const can = useCan();
  const list = useQuery({ queryKey: ['people'], queryFn: () => api.get<PersonSummary[]>('/people') });
  const [text, setText] = useState('');
  const [role, setRole] = useState<PersonRole | ''>('');
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>{list.error.message}</Empty>;
  const q = text.trim().toLowerCase();
  const rows = list.data.filter((p) => (!role || p.roles.includes(role))
    && (!q || [p.personNo, p.nameWithInitials, p.fullName, p.nicNo, p.employeeNo].join(' ').toLowerCase().includes(q)));
  const count = (r: PersonRole) => list.data.filter((p) => p.roles.includes(r)).length;
  return (
    <Page title={t('Personal files')} actions={can('PERSON_EDIT') && <Link to="/people/new" className="inline-flex items-center gap-1.5 rounded-md px-3 py-1.5 bg-gold font-semibold text-navy-night shadow-sm hover:bg-gold-bar"><Plus className="size-4" /> New personal file</Link>}>
      <p className="text-ink-2">Everyone the Commission keeps records about has one person number for life, whether a candidate, an employee, a former employee or a dependant.</p>
      <div className="flex flex-wrap items-center gap-2">
        <input type="search" aria-label={t('Search')} placeholder="Person number, name, NIC or employee number" className="input !w-80" value={text} onChange={(e) => setText(e.target.value)} />
        <div role="group" aria-label="Show" className="flex flex-wrap gap-1">
          {([['', `All (${list.data.length})`], ...(['EMPLOYEE', 'FORMER_EMPLOYEE', 'CANDIDATE', 'DEPENDANT'] as PersonRole[]).map((r) => [r, `${roleLabel[r]}s (${count(r)})`])] as [PersonRole | '', string][]).map(([k, label]) => (
            <button key={k} aria-pressed={role === k} onClick={() => setRole(k)}
              className={`rounded-full border px-3 py-1 text-[13px] font-semibold ${role === k ? 'border-navy-deep bg-navy-deep text-white' : 'border-rule bg-white text-ink-2 hover:text-ink'}`}>{label}</button>
          ))}
        </div>
      </div>
      <div className="card overflow-x-auto">
        {rows.length === 0 ? <Empty>{list.data.length === 0 ? 'No personal files yet.' : 'No personal file matches.'}</Empty> : (
          <table className="w-full">
            <thead><tr><th className="th">Person no.</th><th className="th">{t('Name')}</th><th className="th">NIC</th><th className="th">Role</th><th className="th">Employee no.</th><th className="th num">Data sheet</th><th className="th">Last changed</th></tr></thead>
            <tbody>{rows.map((p) => (
              <tr key={p.id} className="hover:bg-canvas">
                <td className="td font-semibold whitespace-nowrap"><Link to={`/people/${p.id}`} className="link">{p.personNo}</Link></td>
                <td className="td"><Link to={`/people/${p.id}`} className="link">{p.nameWithInitials}</Link></td>
                <td className="td whitespace-nowrap">{p.nicNo ?? <span className="text-ink-2">–</span>}</td>
                <td className="td"><RoleBadges roles={p.roles} /></td>
                <td className="td whitespace-nowrap">{p.employeeNo ?? <span className="text-ink-2">–</span>}</td>
                <td className="td num">{p.versionNo ? `Version ${p.versionNo}` : <span className="text-ink-2">Not filled</span>}</td>
                <td className="td whitespace-nowrap">{showDate(p.updatedAt.slice(0, 10))}</td>
              </tr>
            ))}</tbody>
          </table>
        )}
      </div>
    </Page>
  );
}
