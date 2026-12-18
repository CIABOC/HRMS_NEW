import { useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowLeft, Pencil, ScanLine, UserCheck } from 'lucide-react';
import { useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { api, ApiError, type PersonDetail, type VersionInfo, type FileVersion } from '../../api';
import { showDate, showTime, useCan, useSave } from '../../lib';
import { Button, Dialog, Empty, Facts, FormDialog, Loading, Page, Tabs, TextField, useToast } from '../../ui';
import { Documents } from './Documents';
import { RoleBadges } from './People';
import { emptySheet, SheetView, useSheetForm } from './Sheet';
import { fileScans, useDocumentTypes, Workspace, type Saving } from './Workspace';

const sourceLabel = { MANUAL: 'Entered by hand', SCAN: 'Filled from a scan', SYSTEM: 'Recorded by the system' };

/** Opens a personal file for a new candidate or employee. */
export function NewPerson() {
  const navigate = useNavigate();
  const toast = useToast();
  const client = useQueryClient();
  const form = useSheetForm();
  const types = useDocumentTypes();
  const [params] = useSearchParams();
  const [kind, setKind] = useState<'EMPLOYEE' | 'CANDIDATE'>('EMPLOYEE');
  const [employeeNo, setEmployeeNo] = useState('');
  const [appliedFor, setAppliedFor] = useState('');
  const [busy, setBusy] = useState(false);

  async function save(s: Saving) {
    setBusy(true);
    try {
      const { id } = await api.post<{ id: number }>('/people', { kind, employeeNo, appliedFor, data: s.data, source: s.source, note: s.note || null });
      try {
        await fileScans(id, s.scans, types.data ?? []);
      } catch (e) {
        toast.error(['The file was opened, but the scanned pages could not be filed: ' + (e instanceof ApiError ? e.message : 'try again from Documents.')]);
      }
      void client.invalidateQueries();
      toast.ok('Personal file opened.');
      navigate(`/people/${id}`);
    } catch (e) {
      toast.error(e instanceof ApiError ? e.messages : ['Something went wrong. Try again.']);
      setBusy(false);
    }
  }

  if (form.isPending) return <Loading />;
  if (form.isError) return <Empty>{form.error.message}</Empty>;
  return (
    <Page title="New personal file">
      <Link to="/people" className="link inline-flex items-center gap-1"><ArrowLeft className="size-4" /> Personal files</Link>
      <Workspace sections={form.data} initial={emptySheet()} onSave={(s) => void save(s)} onCancel={() => navigate('/people')} busy={busy}
        saveLabel="Open the personal file" startWithScan={params.get('scan') === '1'}
        top={(
          <div className="card grid gap-4 p-4 sm:grid-cols-2">
            <div>
              <p className="mb-1 font-semibold">This person is</p>
              <div role="radiogroup" className="flex gap-1.5">
                {(['EMPLOYEE', 'CANDIDATE'] as const).map((k) => (
                  <button key={k} type="button" role="radio" aria-checked={kind === k} onClick={() => setKind(k)}
                    className={`rounded-full border px-3 py-1 font-semibold ${kind === k ? 'border-navy-deep bg-navy-deep text-white' : 'border-[#c9cfdc] bg-white hover:border-gold-bar'}`}>
                    {k === 'EMPLOYEE' ? 'A new employee' : 'A candidate'}
                  </button>
                ))}
              </div>
            </div>
            {kind === 'EMPLOYEE'
              ? <TextField label="Employee number" required maxLength={30} value={employeeNo} onChange={(e) => setEmployeeNo(e.target.value)} />
              : <TextField label="Applied for (optional)" maxLength={200} placeholder="For example: Investigation Officer" value={appliedFor} onChange={(e) => setAppliedFor(e.target.value)} />}
          </div>
        )} />
    </Page>
  );
}

type View = 'sheet' | 'documents' | 'family' | 'versions';

export default function PersonPage() {
  const id = Number(useParams().id);
  const can = useCan();
  const [params, setParams] = useSearchParams();
  const view = (params.get('view') ?? 'sheet') as View;
  const person = useQuery({ queryKey: ['person', id], queryFn: () => api.get<PersonDetail>('/people/' + id) });
  const form = useSheetForm();
  const [editing, setEditing] = useState<false | 'hand' | 'scan'>(false);
  const [appoint, setAppoint] = useState(false);

  if (person.isPending || form.isPending) return <Loading />;
  if (person.isError) return <Empty>{person.error.message}</Empty>;
  if (form.isError) return <Empty>{form.error.message}</Empty>;
  const { person: p, file } = person.data;
  const candidate = p.roles.includes('CANDIDATE');

  return (
    <Page title={p.nameWithInitials}
      actions={<>
        {candidate && can('PERSON_EDIT') && can('ESTABLISHMENT_EDIT') && <Button look="primary" onClick={() => setAppoint(true)}><UserCheck className="size-4" /> Appoint as employee</Button>}
      </>}>
      <Link to="/people" className="link inline-flex items-center gap-1"><ArrowLeft className="size-4" /> Personal files</Link>
      <div className="card flex flex-wrap items-center gap-x-8 gap-y-2 border-l-4 !border-l-gold-bright p-4">
        <div><p className="text-[12.5px] text-ink-2">Person number</p><p className="text-lg font-bold tracking-wide text-navy-deep">{p.personNo}</p></div>
        <div><p className="text-[12.5px] text-ink-2">Role</p><RoleBadges roles={p.roles} /></div>
        {p.employeeNo && <div><p className="text-[12.5px] text-ink-2">Employee number</p><p className="font-semibold">{p.employeeNo}</p></div>}
        {person.data.appliedFor && <div><p className="text-[12.5px] text-ink-2">Applied for</p><p className="font-semibold">{person.data.appliedFor}</p></div>}
        <div><p className="text-[12.5px] text-ink-2">NIC</p><p className="font-semibold">{p.nicNo ?? '–'}</p></div>
        <div><p className="text-[12.5px] text-ink-2">Date of birth</p><p className="font-semibold">{showDate(p.dateOfBirth) || '–'}</p></div>
      </div>

      <Tabs<View> tabs={[['sheet', 'Data sheet'], ['documents', 'Documents'], ['family', `Family (${person.data.relations.length})`], ['versions', `Versions (${p.versionNo})`]]}
        value={view} onChange={(v) => { setEditing(false); setParams(v === 'sheet' ? {} : { view: v }, { replace: true }); }} />

      {view === 'sheet' && (editing
        ? <EditSheet key={file?.versionNo ?? 0} personId={id} detail={person.data} scan={editing === 'scan'} onDone={() => setEditing(false)} />
        : (
          <div className="space-y-3">
            <div className="flex flex-wrap items-center gap-2">
              <p className="flex-1 text-ink-2">{file ? <>Version {file.versionNo}, {sourceLabel[file.source].toLowerCase()} by {file.createdBy}, {showTime(file.createdAt)}.</> : 'The data sheet has not been filled in yet.'}</p>
              {can('PERSON_EDIT') && <>
                <Button onClick={() => setEditing('scan')}><ScanLine className="size-4" /> Fill from a scan</Button>
                <Button look="primary" onClick={() => setEditing('hand')}><Pencil className="size-4" /> {file ? 'Edit' : 'Fill in'}</Button>
              </>}
            </div>
            {file && <SheetView sections={form.data} data={file.data} />}
          </div>
        ))}
      {view === 'documents' && <Documents personId={id} />}
      {view === 'family' && <Family detail={person.data} />}
      {view === 'versions' && <Versions personId={id} />}
      {appoint && <AppointDialog personId={id} onClose={() => setAppoint(false)} />}
    </Page>
  );
}

function EditSheet({ personId, detail, scan, onDone }: { personId: number; detail: PersonDetail; scan: boolean; onDone: () => void }) {
  const form = useSheetForm();
  const types = useDocumentTypes();
  const toast = useToast();
  const save = useSave(async (s: Saving) => {
    const r = await api.put<{ versionNo: number }>(`/people/${personId}/file`, { data: s.data, source: s.source, note: s.note || null, baseVersion: detail.file?.versionNo ?? 0 });
    try {
      await fileScans(personId, s.scans, types.data ?? []);
    } catch {
      toast.error(['The data sheet was saved, but the scanned pages could not be filed. Add them from Documents.']);
    }
    return r;
  }, null, (r) => { toast.ok(`Saved as version ${r.versionNo}.`); onDone(); });
  return <Workspace sections={form.data ?? []} initial={detail.file?.data ?? emptySheet()} onSave={save.mutate} onCancel={onDone} busy={save.isPending}
    saveLabel="Save as a new version" startWithScan={scan} />;
}

function Family({ detail }: { detail: PersonDetail }) {
  const named = detail.relations.filter((r) => r.namedHere);
  const of = detail.relations.filter((r) => !r.namedHere);
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <section className="card p-4">
        <h3 className="mb-2 font-bold text-navy-deep">Spouse and dependants</h3>
        {named.length === 0 ? <p className="text-ink-2">None named in the data sheet.</p> : (
          <ul className="divide-y divide-rule">{named.map((r) => (
            <li key={r.personId} className="flex items-center justify-between gap-2 py-2"><Link to={`/people/${r.personId}`} className="link">{r.name}</Link><span className="text-ink-2">{r.relationship} · {r.personNo}</span></li>
          ))}</ul>
        )}
        <p className="mt-2 text-[12.5px] text-ink-2">Add or change them in the data sheet. Each is a person of their own, so their documents and details can be kept too.</p>
      </section>
      {of.length > 0 && (
        <section className="card p-4">
          <h3 className="mb-2 font-bold text-navy-deep">Named in the file of</h3>
          <ul className="divide-y divide-rule">{of.map((r) => (
            <li key={r.personId} className="flex items-center justify-between gap-2 py-2"><Link to={`/people/${r.personId}`} className="link">{r.name}</Link><span className="text-ink-2">{r.relationship} · {r.personNo}</span></li>
          ))}</ul>
        </section>
      )}
    </div>
  );
}

function Versions({ personId }: { personId: number }) {
  const list = useQuery({ queryKey: ['person-versions', personId], queryFn: () => api.get<VersionInfo[]>(`/people/${personId}/versions`) });
  const [open, setOpen] = useState<number | null>(null);
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>{list.error.message}</Empty>;
  if (list.data.length === 0) return <Empty>No versions yet.</Empty>;
  return (
    <div className="card overflow-x-auto">
      <table className="w-full">
        <thead><tr><th className="th">Version</th><th className="th">How</th><th className="th">Note</th><th className="th">By</th><th className="th">When</th></tr></thead>
        <tbody>{list.data.map((v) => (
          <tr key={v.id} className="hover:bg-canvas">
            <td className="td"><button className="link" onClick={() => setOpen(v.versionNo)}>Version {v.versionNo}</button></td>
            <td className="td">{sourceLabel[v.source]}</td><td className="td">{v.note}</td><td className="td">{v.createdBy}</td><td className="td whitespace-nowrap">{showTime(v.createdAt)}</td>
          </tr>
        ))}</tbody>
      </table>
      {open !== null && <VersionDialog personId={personId} versionNo={open} onClose={() => setOpen(null)} />}
    </div>
  );
}

function VersionDialog({ personId, versionNo, onClose }: { personId: number; versionNo: number; onClose: () => void }) {
  const v = useQuery({ queryKey: ['person-version', personId, versionNo], queryFn: () => api.get<FileVersion>(`/people/${personId}/versions/${versionNo}`) });
  const form = useSheetForm();
  return (
    <Dialog title={`Version ${versionNo}`} onClose={onClose} wide>
      {v.isPending || form.isPending ? <Loading /> : v.isError ? <Empty>{v.error.message}</Empty> : (
        <div className="space-y-3">
          <Facts rows={[['How', sourceLabel[v.data.source]], ['By', v.data.createdBy], ['When', showTime(v.data.createdAt)], ['Note', v.data.note]]} />
          <SheetView sections={form.data ?? []} data={v.data.data} />
        </div>
      )}
    </Dialog>
  );
}

function AppointDialog({ personId, onClose }: { personId: number; onClose: () => void }) {
  const [no, setNo] = useState('');
  const save = useSave(() => api.post(`/people/${personId}/appoint`, { employeeNo: no }), 'Appointed. The person keeps the same person number.', onClose);
  return (
    <FormDialog title="Appoint as employee" onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action="Appoint">
      <p className="text-ink-2">The candidate becomes an employee. Their personal file, person number and documents stay as they are.</p>
      <TextField label="Employee number" required maxLength={30} autoFocus value={no} onChange={(e) => setNo(e.target.value)} />
    </FormDialog>
  );
}
