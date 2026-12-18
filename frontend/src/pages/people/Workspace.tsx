import { useQuery } from '@tanstack/react-query';
import { ScanLine } from 'lucide-react';
import { useState, type ReactNode } from 'react';
import { api, type DocumentType, type FileData, type FileSource, type FormSection } from '../../api';
import { Button, TextField } from '../../ui';
import { ScanPanel } from './ScanPanel';
import { SheetEditor } from './Sheet';

export const useDocumentTypes = () => useQuery({ queryKey: ['document-types'], queryFn: () => api.get<DocumentType[]>('/person-form/document-types') });

/** The checklist entry under which scans of the data sheet itself are filed. */
export const DATA_SHEET_CODE = '00';

/** Files the scanned pages of the data sheet with the person's documents: the first page opens the document, the rest join it. */
export async function fileScans(personId: number, files: File[], types: DocumentType[]) {
  const type = types.find((d) => d.code === DATA_SHEET_CODE && d.active);
  if (!type || files.length === 0) return;
  const first = new FormData();
  first.set('documentTypeId', String(type.id));
  first.set('remarks', 'Scanned Personal Data Sheet');
  first.set('file', files[0]);
  const { id } = await api.post<{ id: number }>(`/people/${personId}/documents`, first);
  for (const f of files.slice(1)) {
    const more = new FormData();
    more.set('file', f);
    await api.post(`/people/${personId}/documents/${id}/files`, more);
  }
}

export interface Saving { data: FileData; source: FileSource; note: string; scans: File[] }

/** The data sheet being filled in, by hand or from a scan, with the scan beside it to check against. */
export function Workspace({ sections, initial, onSave, onCancel, busy, saveLabel, top, startWithScan }: {
  sections: FormSection[]; initial: FileData; onSave: (s: Saving) => void; onCancel: () => void; busy: boolean; saveLabel: string; top?: ReactNode; startWithScan?: boolean;
}) {
  const [data, setData] = useState<FileData>(initial);
  const [scan, setScan] = useState(!!startWithScan);
  const [files, setFiles] = useState<File[]>([]);
  const [fromScan, setFromScan] = useState<Record<string, string>>({});
  const [note, setNote] = useState('');
  const used = Object.keys(fromScan).length > 0 || files.length > 0;
  return (
    <form onSubmit={(e) => { e.preventDefault(); onSave({ data, source: used ? 'SCAN' : 'MANUAL', note, scans: files }); }}
      className={`grid items-start gap-4 ${scan ? 'xl:grid-cols-[minmax(0,1fr)_420px]' : ''}`}>
      <div className="min-w-0 space-y-4">
        {top}
        {!scan && (
          <div className="flex flex-wrap items-center gap-3 rounded-xl border border-dashed border-gold-bar bg-gold-tint px-4 py-3">
            <ScanLine className="size-5 text-gold-bar" />
            <p className="flex-1 text-ink-2">Have the paper form? Scan or photograph it and let the system fill in what it can read.</p>
            <Button onClick={() => setScan(true)}><ScanLine className="size-4" /> Fill from a scan</Button>
          </div>
        )}
        <SheetEditor sections={sections} value={data} onChange={setData} fromScan={fromScan} />
        <div className="card sticky bottom-0 z-10 flex flex-wrap items-end gap-3 p-3 shadow-lg">
          <TextField label="Note for this version (optional)" wrap="min-w-60 flex-1" maxLength={500} placeholder="For example: corrected the address" value={note} onChange={(e) => setNote(e.target.value)} />
          <Button onClick={onCancel}>Cancel</Button>
          <Button type="submit" look="primary" disabled={busy}>{saveLabel}</Button>
        </div>
      </div>
      {scan && (
        <div className="xl:sticky xl:top-4">
          <ScanPanel sections={sections} files={files} onFiles={setFiles} onClose={() => setScan(false)}
            onSuggest={(found) => {
              // A suggestion only fills an empty answer: what someone typed is never replaced.
              const fields = { ...data.fields };
              const marked: Record<string, string> = {};
              Object.entries(found).forEach(([code, s]) => { if (!fields[code]) { fields[code] = s.value; marked[code] = s.value; } });
              setData({ ...data, fields });
              setFromScan(marked);
            }} />
        </div>
      )}
    </form>
  );
}
