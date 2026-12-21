import { useQuery } from '@tanstack/react-query';
import { CircleAlert, CircleCheck, Circle, Download, FilePlus2, Paperclip, Trash2 } from 'lucide-react';
import { useRef, useState } from 'react';
import { api, type DocumentType, type PersonDocument } from '../../api';
import { useI18n } from '../../i18n';
import { showDate, today, useCan, useSave } from '../../lib';
import { Button, Empty, Field, FormDialog, Loading, TextField } from '../../ui';
import { useDocumentTypes } from './Workspace';

const typeName = (d: DocumentType, lang: string) => (lang === 'si' ? d.nameSi : lang === 'ta' ? d.nameTa : null) ?? d.nameEn;

/** The personal file checklist: every kind of document, what has been filed under it and what is still missing. */
export function Documents({ personId }: { personId: number }) {
  const { lang } = useI18n();
  const can = useCan();
  const types = useDocumentTypes();
  const docs = useQuery({ queryKey: ['person-documents', personId], queryFn: () => api.get<PersonDocument[]>(`/people/${personId}/documents`) });
  const [adding, setAdding] = useState<DocumentType | null>(null);
  const remove = useSave((docId: number) => api.del(`/people/${personId}/documents/${docId}`), 'Document removed.');
  const addPage = useSave(({ docId, file }: { docId: number; file: File }) => {
    const f = new FormData();
    f.set('file', file);
    return api.post(`/people/${personId}/documents/${docId}/files`, f);
  }, 'Page added.');

  if (types.isPending || docs.isPending) return <Loading />;
  if (types.isError) return <Empty>{types.error.message}</Empty>;
  if (docs.isError) return <Empty>{docs.error.message}</Empty>;

  const byType = new Map<number, PersonDocument[]>();
  docs.data.forEach((d) => byType.set(d.documentTypeId, [...(byType.get(d.documentTypeId) ?? []), d]));
  const shown = types.data.filter((t) => t.active || byType.has(t.id));
  const top = shown.filter((t) => t.parentId === null);
  const required = shown.filter((t) => t.required && t.active);
  const filed = required.filter((t) => byType.has(t.id)).length;
  const editable = can('PERSON_EDIT');

  const row = (t: DocumentType, child: boolean) => {
    const list = byType.get(t.id) ?? [];
    const Icon = list.length ? CircleCheck : t.required ? CircleAlert : Circle;
    return (
      <li key={t.id} className={`py-2.5 ${child ? 'pl-8' : ''}`}>
        <div className="flex flex-wrap items-center gap-2">
          <Icon className={`size-4.5 shrink-0 ${list.length ? 'text-green-ink' : t.required ? 'text-amber-line' : 'text-[#b6bdcb]'}`} aria-hidden />
          <span className="w-12 shrink-0 font-semibold text-ink-2">{t.code}</span>
          <span className="min-w-0 flex-1">{typeName(t, lang)}{t.fileFormat === 'PDF' && <span className="ml-2 rounded bg-navy-tint px-1.5 text-[11px] font-semibold text-navy-deep">PDF</span>}{t.required && !list.length && <span className="ml-2 text-[12.5px] font-semibold text-amber-ink">Needed</span>}</span>
          {editable && t.active && <Button look="quiet" className="!py-0.5" onClick={() => setAdding(t)}><FilePlus2 className="size-4" /> File a document</Button>}
        </div>
        {list.length > 0 && (
          <ul className="mt-1.5 ml-[4.25rem] space-y-1.5">
            {list.map((d) => (
              <li key={d.id} className="rounded-lg border border-rule bg-canvas/60 px-3 py-2">
                <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[13px]">
                  {d.documentDate && <span>Dated {showDate(d.documentDate)}</span>}
                  {d.referenceNo && <span>Ref. {d.referenceNo}</span>}
                  {d.remarks && <span className="text-ink-2">{d.remarks}</span>}
                  <span className="ml-auto text-ink-2">Filed by {d.createdBy}, {showDate(d.createdAt.slice(0, 10))}</span>
                  {editable && <PageButton onPick={(file) => addPage.mutate({ docId: d.id, file })} />}
                  {editable && <button type="button" onClick={() => window.confirm('Remove this document and its pages from the file?') && remove.mutate(d.id)} aria-label="Remove this document" className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button>}
                </div>
                <ul className="mt-1 flex flex-wrap gap-x-4 gap-y-1">
                  {d.files.map((f, i) => (
                    <li key={f.id}><a href={`/api/people/${personId}/documents/${d.id}/files/${f.id}`} className="link inline-flex items-center gap-1 text-[13px]"><Download className="size-3.5" />{d.files.length > 1 ? `Page ${i + 1}: ` : ''}{f.fileName}</a></li>
                  ))}
                </ul>
              </li>
            ))}
          </ul>
        )}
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
        <p className="text-[12.5px] text-ink-2">PDF, PNG or JPEG, up to 10 MB a page. Scans of documents marked PDF are stored as PDF. Every view and download is recorded in the audit trail.</p>
      </div>
      <ul className="card divide-y divide-rule px-4">
        {top.map((t) => [row(t, false), ...shown.filter((c) => c.parentId === t.id).map((c) => row(c, true))])}
      </ul>
      {adding && <FileDialog personId={personId} type={adding} name={typeName(adding, lang)} onClose={() => setAdding(null)} />}
    </div>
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
