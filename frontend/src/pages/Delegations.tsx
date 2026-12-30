import { useQuery } from '@tanstack/react-query';
import { Plus } from 'lucide-react';
import { useState } from 'react';
import { api, type Delegation, type WorkflowOptions } from '../api';
import { showDate, showTime, today, useCan, useMe, useSave } from '../lib';
import { AreaField, Badge, Button, Empty, FormDialog, Loading, Page, SelectField, TextField } from '../ui';

const state = (d: Delegation) =>
  d.revokedAt ? <Badge tone="grey">Ended early</Badge>
    : d.inForce ? <Badge tone="green">In force</Badge>
      : d.validFrom > today() ? <Badge tone="blue">Starts {showDate(d.validFrom)}</Badge>
        : <Badge tone="grey">Expired</Badge>;

/** Letting someone else decide one's approvals for a period, for example during leave (SRS 3.22). */
export default function Delegations() {
  const me = useMe();
  const can = useCan();
  const admin = can('WORKFLOW_ADMIN');
  const list = useQuery({ queryKey: ['delegations'], queryFn: () => api.get<Delegation[]>('/workflow/delegations') });
  const options = useQuery({ queryKey: ['workflow-options'], queryFn: () => api.get<WorkflowOptions>('/workflow/options') });
  const [adding, setAdding] = useState(false);
  const revoke = useSave((id: number) => api.post(`/workflow/delegations/${id}/revoke`), 'Delegation ended.');
  const processName = (code: string | null) => (code ? options.data?.processes.find((p) => p.value === code)?.label ?? code : 'All approvals');
  return (
    <Page title="Delegations" actions={<Button look="primary" onClick={() => setAdding(true)}><Plus className="size-4" /> Delegate my approvals</Button>}>
      <p className="text-ink-2">While a delegation is in force, the person named can approve, return or reject on your behalf. Their decisions are recorded as made for you. {admin ? 'As workflow administrator you see and can end everyone’s delegations.' : ''}</p>
      <div className="card overflow-x-auto">
        {list.isPending ? <Loading /> : list.isError ? <Empty>{list.error.message}</Empty> : list.data.length === 0 ? <Empty>No delegations.</Empty> : (
          <table className="w-full">
            <thead><tr><th className="th">From</th><th className="th">To</th><th className="th">Approvals</th><th className="th">Period</th><th className="th">Reason</th><th className="th">Status</th><th className="th"><span className="sr-only">Actions</span></th></tr></thead>
            <tbody>{list.data.map((d) => (
              <tr key={d.id} className="hover:bg-canvas">
                <td className="td">{d.delegator}</td>
                <td className="td">{d.delegate}</td>
                <td className="td">{processName(d.processCode)}</td>
                <td className="td whitespace-nowrap">{showDate(d.validFrom)} to {showDate(d.lastDay)}</td>
                <td className="td">{d.reason}<span className="block text-[12.5px] text-ink-2">Recorded by {d.createdBy}, {showTime(d.createdAt)}{d.revokedBy && `; ended by ${d.revokedBy}, ${showTime(d.revokedAt)}`}</span></td>
                <td className="td">{state(d)}</td>
                <td className="td num">{!d.revokedAt && d.lastDay >= today() && (admin || d.delegator.toLowerCase() === me.username.toLowerCase()) &&
                  <Button look="quiet" className="!py-0" onClick={() => window.confirm('End this delegation now?') && revoke.mutate(d.id)}>End</Button>}</td>
              </tr>
            ))}</tbody>
          </table>
        )}
      </div>
      {adding && options.data && <DelegationDialog options={options.data} admin={admin} onClose={() => setAdding(false)} />}
    </Page>
  );
}

function DelegationDialog({ options, admin, onClose }: { options: WorkflowOptions; admin: boolean; onClose: () => void }) {
  const me = useMe();
  const [f, setF] = useState({ delegator: me.username, delegate: '', processCode: '', validFrom: today(), lastDay: today(), reason: '' });
  const save = useSave(() => api.post('/workflow/delegations', { ...f, processCode: f.processCode || null }), 'Delegation recorded.', onClose);
  const people = options.users.filter((u) => u.value.toLowerCase() !== f.delegator.toLowerCase());
  return (
    <FormDialog title="Delegate approvals" onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action="Delegate">
      {admin && (
        <SelectField label="Whose approvals" required value={f.delegator} onChange={(e) => setF({ ...f, delegator: e.target.value })}>
          {options.users.map((u) => <option key={u.value} value={u.value}>{u.label} ({u.value})</option>)}
        </SelectField>
      )}
      <SelectField label="Act for them" required value={f.delegate} onChange={(e) => setF({ ...f, delegate: e.target.value })}>
        <option value="">Choose a person</option>
        {people.map((u) => <option key={u.value} value={u.value}>{u.label} ({u.value})</option>)}
      </SelectField>
      <SelectField label="Which approvals" value={f.processCode} onChange={(e) => setF({ ...f, processCode: e.target.value })}>
        <option value="">All approvals</option>
        {options.processes.map((p) => <option key={p.value} value={p.value}>{p.label}</option>)}
      </SelectField>
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="First day" type="date" required min={today()} value={f.validFrom} onChange={(e) => setF({ ...f, validFrom: e.target.value })} />
        <TextField label="Last day" type="date" required min={f.validFrom} value={f.lastDay} onChange={(e) => setF({ ...f, lastDay: e.target.value })} />
      </div>
      <AreaField label="Reason" required maxLength={2000} placeholder="For example: annual leave, official travel" value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} />
    </FormDialog>
  );
}
