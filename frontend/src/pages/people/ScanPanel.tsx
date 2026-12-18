import { ScanLine, Upload, X } from 'lucide-react';
import { useEffect, useMemo, useRef, useState } from 'react';
import type { FormSection } from '../../api';
import { Button } from '../../ui';
import { readPages, suggest, type Suggestion } from './scan';

/**
 * Reads photographed or scanned pages of the paper data sheet and proposes answers. Nothing is saved from here: the
 * answers go into the form, marked, for a person to check against the page shown beside it.
 */
export function ScanPanel({ sections, files, onFiles, onSuggest, onClose }: {
  sections: FormSection[]; files: File[]; onFiles: (f: File[]) => void;
  onSuggest: (found: Record<string, Suggestion>) => void; onClose: () => void;
}) {
  const input = useRef<HTMLInputElement>(null);
  const [progress, setProgress] = useState<{ share: number; status: string } | null>(null);
  const [text, setText] = useState<string | null>(null);
  const [found, setFound] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [page, setPage] = useState(0);
  const urls = useMemo(() => files.map((f) => URL.createObjectURL(f)), [files]);
  useEffect(() => () => urls.forEach((u) => URL.revokeObjectURL(u)), [urls]);

  async function read() {
    setError(null);
    setText(null);
    setFound(null);
    try {
      const t = await readPages(files, (share, status) => setProgress({ share, status }));
      const s = suggest(t, sections);
      setText(t);
      setFound(Object.keys(s).length);
      onSuggest(s);
    } catch (e) {
      setError('The pages could not be read. ' + (e instanceof Error ? e.message : ''));
    } finally {
      setProgress(null);
    }
  }

  return (
    <aside className="card flex flex-col gap-3 p-4" aria-label="Fill from a scan">
      <div className="flex items-start justify-between gap-2">
        <div>
          <h2 className="flex items-center gap-1.5 font-bold text-navy-deep"><ScanLine className="size-4.5 text-gold-bar" /> Fill from a scan</h2>
          <p className="text-[12.5px] text-ink-2">Photos or scans of the Personal Data Sheet (JPEG or PNG), one per page. They are read on this computer and filed with the record when you save.</p>
        </div>
        <button type="button" onClick={onClose} aria-label="Close the scan panel" className="rounded p-1 text-ink-2 hover:bg-canvas"><X className="size-4" /></button>
      </div>

      <input ref={input} type="file" multiple accept="image/png,image/jpeg" className="hidden" aria-label="Choose the scanned pages"
        onChange={(e) => { const list = [...(e.target.files ?? [])]; if (list.length) { onFiles(list); setPage(0); setText(null); setFound(null); } e.target.value = ''; }} />
      <div className="flex flex-wrap gap-2">
        <Button onClick={() => input.current?.click()} disabled={!!progress}><Upload className="size-4" /> {files.length ? 'Choose other pages' : 'Choose the pages'}</Button>
        {files.length > 0 && <Button look="primary" onClick={() => void read()} disabled={!!progress}><ScanLine className="size-4" /> Read {files.length} {files.length === 1 ? 'page' : 'pages'}</Button>}
      </div>

      {progress && (
        <div role="status">
          <div className="h-2 overflow-hidden rounded-full bg-gold-soft"><div className="h-full bg-gold-bar transition-[width]" style={{ width: `${Math.round(progress.share * 100)}%` }} /></div>
          <p className="mt-1 text-[12.5px] text-ink-2">{progress.status}…</p>
        </div>
      )}
      {error && <p role="alert" className="rounded-lg bg-red-tint px-3 py-2 text-red-ink">{error}</p>}
      {found !== null && (
        <p role="status" className={`rounded-lg px-3 py-2 ${found ? 'bg-gold-tint text-gold-ink' : 'bg-amber-tint text-amber-ink'}`}>
          {found
            ? <>Filled <b>{found}</b> {found === 1 ? 'answer' : 'answers'}, marked <b>from scan, check</b>. Compare each with the page before saving.</>
            : 'No answers could be recognised. Handwriting is often not readable this way: enter the answers from the page below.'}
        </p>
      )}

      {files.length > 0 && (
        <div>
          {files.length > 1 && (
            <div className="mb-2 flex flex-wrap gap-1" role="tablist" aria-label="Pages">
              {files.map((_, i) => <button key={i} role="tab" aria-selected={page === i} onClick={() => setPage(i)} className={`rounded-md px-2 py-0.5 text-[12.5px] font-semibold ${page === i ? 'bg-navy-deep text-white' : 'bg-canvas text-ink-2 hover:text-ink'}`}>Page {i + 1}</button>)}
            </div>
          )}
          <a href={urls[page]} target="_blank" rel="noreferrer" title="Open the page in full size">
            <img src={urls[page]} alt={`Page ${page + 1} of the scanned data sheet`} className="max-h-[60vh] w-full rounded-lg border border-rule object-contain" />
          </a>
        </div>
      )}
      {text && (
        <details className="text-[12.5px]">
          <summary className="cursor-pointer font-semibold text-ink-2">Text read from the pages</summary>
          <pre className="mt-1 max-h-60 overflow-auto rounded-lg bg-canvas p-2 whitespace-pre-wrap">{text}</pre>
        </details>
      )}
    </aside>
  );
}
