import { useQuery } from '@tanstack/react-query';
import { Ban, CircleAlert, CircleCheck, Circle, Download, FilePlus2, Lock, Paperclip } from 'lucide-react';
import { useRef, useState } from 'react';
import { api, type DocumentType, type PersonDocument } from '../../api';
import { useI18n } from '../../i18n';
import { showDate, today, useCan, useSave } from '../../lib';
import { AreaField, Badge, Button, Empty, Field, FormDialog, Loading, TextField } from '../../ui';
import { useDocumentTypes } from './Workspace';

const typeName = (d: DocumentType, lang: string) => (lang === 'si' ? d.nameSi : lang === 'ta' ? d.nameTa : null) ?? d.nameEn;

/** The personal file checklist: every kind of document, what has been filed under it and what is still missing. */
export function Documents({ personId }: { personId: number }) {
  const { lang } = useI18n();
  const can = useCan();
  const types = useDocumentTypes();
  const docs = useQuery({ queryKey: ['person-documents', personId], queryFn: () => api.get<PersonDocument[]>(`/people/${personId}/documents`) });
  const [adding, setAdding] = useState<DocumentType | null>(null);
  const [voiding, setVoiding] = useState<PersonDocument | null>(null);
  const [showVoided, setShowVoided] = useState(false);
  const addPage = useSave(({ docId, file }: { docId: number; file: File }) => {
    const f = new FormData();
    f.set('file', file);
    return api.post(`/people/${personId}/documents/${docId}/files`, f);
  }, 'Page added.');

  if (types.isPending || docs.isPending) return <Loading />;
  if (types.isError) return <Empty>{types.error.message}</Empty>;
  if (docs.isError) return <Empty>{docs.error.message}</Empty>;

  // Voided documents stay on record but do not count towards the checklist.
  const current = docs.data.filter((d) => !d.voidedAt);
  const voided = docs.data.filter((d) => d.voidedAt);
  const byType = new Map<number, PersonDocument[]>();
  current.forEach((d) => byType.set(d.documentTypeId, [...(byType.get(d.documentTypeId) ?? []), d]));
  const voidedByType = new Map<number, PersonDocument[]>();
  voided.forEach((d) => voidedByType.set(d.documentTypeId, [...(voidedByType.get(d.documentTypeId) ?? []), d]));
  const shown = types.data.filter((t) => t.active || byType.has(t.id) || (showVoided && voidedByType.has(t.id)));
  const top = shown.filter((t) => t.parentId === null);
  const required = shown.filter((t) => t.required && t.active);
  const filed = required.filter((t) => byType.has(t.id)).length;
  const editable = can('PERSON_EDIT');
  const canFile = (t: DocumentType) => editable && t.active && (!t.restricted || can('PERSON_RESTRICTED'));

  const entry = (d: PersonDocument) => (
    <li key={d.id} className={`rounded-lg border px-3 py-2 ${d.voidedAt ? 'border-dashed border-rule bg-white text-ink-2' : 'border-rule bg-canvas/60'}`}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[13px]">
        {d.voidedAt && <Badge tone="grey">Voided</Badge>}
        {d.withheld && <span className="inline-flex items-center gap-1 font-semibold text-red-ink"><Lock className="size-3.5" aria-hidden /> Restricted: details withheld</span>}
        {d.documentDate && <span className={d.voidedAt ? 'line-through' : ''}>Dated {showDate(d.documentDate)}</span>}
        {d.referenceNo && <span className={d.voidedAt ? 'line-through' : ''}>Ref. {d.referenceNo}</span>}
        {d.remarks && <span className="text-ink-2">{d.remarks}</span>}
        <span className="ml-auto text-ink-2">Filed by {d.createdBy}, {showDate(d.createdAt.slice(0, 10))}</span>
        {editable && !d.voidedAt && !d.withheld && <PageButton onPick={(file) => addPage.mutate({ docId: d.id, file })} />}
        {editable && !d.voidedAt && !d.withheld && <Button look="quiet" className="!py-0 !text-red-ink" onClick={() => setVoiding(d)}><Ban className="size-3.5" /> Void</Button>}
      </div>
      {d.voidedAt && <p className="mt-1 text-[12.5px]">Voided by {d.voidedBy} on {showDate(d.voidedAt.slice(0, 10))}{d.voidReason ? `: ${d.voidReason}` : ''}</p>}
      {d.files.length > 0 && (
        <ul className="mt-1 flex flex-wrap gap-x-4 gap-y-1">
          {d.files.map((f, i) => (
            <li key={f.id}><a href={`/api/people/${personId}/documents/${d.id}/files/${f.id}`} className="link inline-flex items-center gap-1 text-[13px]"><Download className="size-3.5" />{d.files.length > 1 ? `Page ${i + 1}: ` : ''}{f.fileName}</a></li>
          ))}
        </ul>
      )}
    </li>
  );

  const row = (t: DocumentType, child: boolean) => {
    const list = byType.get(t.id) ?? [];
    const old = showVoided ? voidedByType.get(t.id) ?? [] : [];
    const Icon = list.length ? CircleCheck : t.required ? CircleAlert : Circle;
    return (
      <li key={t.id} className={`py-2.5 ${child ? 'pl-8' : ''}`}>
        <div className="flex flex-wrap items-center gap-2">
          <Icon className={`size-4.5 shrink-0 ${list.length ? 'text-green-ink' : t.required ? 'text-amber-line' : 'text-[#b6bdcb]'}`} aria-hidden />
          <span className="w-12 shrink-0 font-semibold text-ink-2">{t.code}</span>
          <span className="min-w-0 flex-1">{typeName(t, lang)}
            {t.fileFormat === 'PDF' && <span className="ml-2 rounded bg-navy-tint px-1.5 text-[11px] font-semibold text-navy-deep">PDF</span>}
            {t.restricted && <span className="ml-2 inline-flex items-center gap-0.5 rounded bg-red-tint px-1.5 text-[11px] font-semibold text-red-ink"><Lock className="size-3" aria-hidden /> Restricted</span>}
            {t.required && !list.length && <span className="ml-2 text-[12.5px] font-semibold text-amber-ink">Needed</span>}</span>
          {canFile(t) && <Button look="quiet" className="!py-0.5" onClick={() => setAdding(t)}><FilePlus2 className="size-4" /> File a document</Button>}
        </div>
        {list.length + old.length > 0 && <ul className="mt-1.5 ml-[4.25rem] space-y-1.5">{[...list, ...old].map(entry)}</ul>}
      </li>
    );
  };

  return (
    <div className="space-y-3">
      <div className="card flex flex-wrap items-center gap-4 p-4">
        <div className="flex-1">
          <p className="font-bold text-navy-deep">{filed} of {required.length} needed documents filed</p>
          <div className="mt-1.5 h-2 max-w-md overflow-hidden rounded-full bg-gold-soft"><div className="h-full bg-gold-bar" style={{ width: `${required.length ? (filed / required.length) * 100 : 100}%` }} /></div>
        </div>
        {voided.length > 0 && <Button look="quiet" aria-pressed={showVoided} onClick={() => setShowVoided(!showVoided)}>{showVoided ? 'Hide' : 'Show'} voided documents ({voided.length})</Button>}
        <p className="text-[12.5px] text-ink-2">PDF, PNG or JPEG, up to 10 MB a page. Scans of documents marked PDF are stored as PDF. Every view and download is recorded in the audit trail.</p>
      </div>
      <ul className="card divide-y divide-rule px-4">
        {top.map((t) => [row(t, false), ...shown.filter((c) => c.parentId === t.id).map((c) => row(c, true))])}
      </ul>
      {voiding && <VoidDialog personId={personId} doc={voiding} name={typeName(types.data.find((t) => t.id === voiding.documentTypeId)!, lang)} onClose={() => setVoiding(null)} />}
      {adding && <FileDialog personId={personId} type={adding} name={typeName(adding, lang)} onClose={() => setAdding(null)} />}
    </div>
  );
}

/** Documents are never deleted. One filed by mistake, or in the wrong file, is voided with a reason and stays on record. */
function VoidDialog({ personId, doc, name, onClose }: { personId: number; doc: PersonDocument; name: string; onClose: () => void }) {
  const [reason, setReason] = useState('');
  const save = useSave(() => api.post(`/people/${personId}/documents/${doc.id}/void`, { reason }), 'Document voided.', onClose);
  return (
    <FormDialog title={`Void: ${name}`} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action="Void the document">
      <p className="text-ink-2">The document and its pages are kept and can still be opened, but it no longer counts as filed. This cannot be undone; file a new document if needed.</p>
      <AreaField label="Reason" required maxLength={1000} placeholder="For example: filed in the wrong personal file" value={reason} onChange={(e) => setReason(e.target.value)} />
    </FormDialog>
  );
}

function PageButton({ onPick }: { onPick: (f: File) => void }) {
  const input = useRef<HTMLInputElement>(null);
  return (
    <>
      <input ref={input} type="file" accept=".pdf,.png,.jpg,.jpeg" className="hidden" aria-label="Choose a page to add"
        onChange={(e) => { const f = e.target.files?.[0]; if (f) onPick(f); e.target.value = ''; }} />
      <Button look="quiet" className="!py-0" onClick={() => input.current?.click()}><Paperclip className="size-3.5" /> Add a page</Button>
    </>
  );
}

function FileDialog({ personId, type, name, onClose }: { personId: number; type: DocumentType; name: string; onClose: () => void }) {
  const [file, setFile] = useState<File | null>(null);
  const [f, setF] = useState({ documentDate: '', referenceNo: '', remarks: '' });
  const save = useSave(() => {
    const body = new FormData();
    body.set('documentTypeId', String(type.id));
    if (f.documentDate) body.set('documentDate', f.documentDate);
    if (f.referenceNo) body.set('referenceNo', f.referenceNo);
    if (f.remarks) body.set('remarks', f.remarks);
    body.set('file', file!);
    return api.post(`/people/${personId}/documents`, body);
  }, 'Document filed.', onClose);
  return (
    <FormDialog title={`File: ${name}`} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} action="File the document">
      <Field label="Scanned document" hint={type.fileFormat === 'PDF' ? 'PDF, or a PNG or JPEG scan that is turned into a PDF; up to 10 MB. Add more pages after filing.' : 'PDF, PNG or JPEG, up to 10 MB. Add more pages after filing.'}>
        {(id) => <input id={id} type="file" required accept=".pdf,.png,.jpg,.jpeg" className="input" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />}
      </Field>
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="Date of the document" type="date" max={today()} value={f.documentDate} onChange={(e) => setF({ ...f, documentDate: e.target.value })} />
        <TextField label="Reference number" maxLength={120} value={f.referenceNo} onChange={(e) => setF({ ...f, referenceNo: e.target.value })} />
      </div>
      <TextField label="Remarks" maxLength={1000} value={f.remarks} onChange={(e) => setF({ ...f, remarks: e.target.value })} />
    </FormDialog>
  );
}
