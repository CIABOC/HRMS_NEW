import { CircleAlert, CircleCheck, Download, Paperclip, Trash2, X } from 'lucide-react';
import {
  createContext, useCallback, useContext, useEffect, useId, useMemo, useRef, useState,
  type ButtonHTMLAttributes, type InputHTMLAttributes, type ReactNode, type SelectHTMLAttributes, type TextareaHTMLAttributes,
} from 'react';
import type { Attachment, Coverage, RequestStatus } from './api';
import { useI18n } from './i18n';

// ---- toasts -----------------------------------------------------------------------------------------------------

interface Toast { id: number; kind: 'ok' | 'error'; messages: string[] }
const ToastContext = createContext<{ ok: (m: string) => void; error: (m: string[]) => void }>(null!);
export const useToast = () => useContext(ToastContext);

export function ToastProvider({ children }: { children: ReactNode }) {
  const [list, setList] = useState<Toast[]>([]);
  const next = useRef(0);
  const close = useCallback((id: number) => setList((l) => l.filter((t) => t.id !== id)), []);
  const add = useCallback((kind: Toast['kind'], messages: string[]) => {
    const id = ++next.current;
    setList((l) => [...l.slice(-2), { id, kind, messages }]);
    setTimeout(() => close(id), kind === 'ok' ? 4000 : 12000);
  }, [close]);
  const value = useMemo(() => ({ ok: (m: string) => add('ok', [m]), error: (m: string[]) => add('error', m) }), [add]);
  return (
    <ToastContext.Provider value={value}>
      {children}
      <div className="fixed right-4 bottom-4 z-[70] flex w-[min(400px,calc(100vw-2rem))] flex-col gap-2" aria-live="assertive">
        {list.map((t) => (
          <div key={t.id} role={t.kind === 'error' ? 'alert' : 'status'}
            className={`slide-in flex gap-3 rounded-xl border bg-white p-3 shadow-lg ${t.kind === 'error' ? 'border-red-ink/40' : 'border-green-ink/40'}`}>
            {t.kind === 'error' ? <CircleAlert className="mt-0.5 size-5 shrink-0 text-red-ink" /> : <CircleCheck className="mt-0.5 size-5 shrink-0 text-green-ink" />}
            <div className="min-w-0 flex-1 space-y-1 break-words">{t.messages.map((m, i) => <p key={i}>{m}</p>)}</div>
            <button onClick={() => close(t.id)} aria-label="Dismiss" className="self-start rounded p-0.5 text-ink-2 hover:bg-canvas"><X className="size-4" /></button>
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}

// ---- buttons and fields -----------------------------------------------------------------------------------------

const looks = {
  primary: 'bg-violet-deep text-white hover:bg-[#3c4197]',
  plain: 'border border-[#b9c4d3] bg-white text-ink hover:bg-canvas',
  danger: 'border border-red-ink/40 bg-white text-red-ink hover:bg-red-tint',
  quiet: 'text-violet-deep hover:bg-violet-tint',
};
export function Button({ look = 'plain', className = '', ...p }: ButtonHTMLAttributes<HTMLButtonElement> & { look?: keyof typeof looks }) {
  return <button type="button" {...p}
    className={`inline-flex items-center justify-center gap-1.5 rounded-lg px-3 py-1.5 font-semibold whitespace-nowrap transition-colors disabled:opacity-50 ${looks[look]} ${className}`} />;
}

export function Field({ label, hint, children, className = '' }: { label: string; hint?: ReactNode; children: (id: string) => ReactNode; className?: string }) {
  const id = useId();
  return (
    <div className={className}>
      <label htmlFor={id} className="mb-1 block font-semibold">{label}</label>
      {children(id)}
      {hint && <p className="mt-1 text-[12.5px] text-ink-2">{hint}</p>}
    </div>
  );
}
type FieldProps = { label: string; hint?: ReactNode; wrap?: string };
export const TextField = ({ label, hint, wrap, ...p }: FieldProps & InputHTMLAttributes<HTMLInputElement>) =>
  <Field label={label} hint={hint} className={wrap}>{(id) => <input id={id} className="input" {...p} />}</Field>;
export const AreaField = ({ label, hint, wrap, ...p }: FieldProps & TextareaHTMLAttributes<HTMLTextAreaElement>) =>
  <Field label={label} hint={hint} className={wrap}>{(id) => <textarea id={id} rows={3} className="input" {...p} />}</Field>;
export const SelectField = ({ label, hint, wrap, children, ...p }: FieldProps & SelectHTMLAttributes<HTMLSelectElement>) =>
  <Field label={label} hint={hint} className={wrap}>{(id) => <select id={id} className="input" {...p}>{children}</select>}</Field>;
export const CheckField = ({ label, ...p }: { label: string } & InputHTMLAttributes<HTMLInputElement>) =>
  <label className="flex items-center gap-2"><input type="checkbox" className="size-4 accent-violet-deep" {...p} /> {label}</label>;

// ---- dialog and drawer ------------------------------------------------------------------------------------------

/** Built on the native dialog element: focus trap, Escape and backdrop come from the browser. */
export function Dialog({ title, onClose, children, wide, side }: { title: string; onClose: () => void; children: ReactNode; wide?: boolean; side?: boolean }) {
  const ref = useRef<HTMLDialogElement>(null);
  const heading = useId();
  const { t } = useI18n();
  useEffect(() => {
    const d = ref.current!;
    if (!d.open) d.showModal();
  }, []);
  return (
    <dialog ref={ref} aria-labelledby={heading} onCancel={(e) => { e.preventDefault(); onClose(); }}
      onMouseDown={(e) => e.target === ref.current && onClose()}
      className={side
        ? 'slide-in m-0 ml-auto h-dvh max-h-none w-[min(520px,100vw)] max-w-none bg-white text-ink shadow-2xl backdrop:bg-ink/25'
        : `m-auto max-h-[92dvh] rounded-2xl bg-white text-ink shadow-2xl backdrop:bg-ink/35 ${wide ? 'w-[min(760px,calc(100vw-2rem))]' : 'w-[min(520px,calc(100vw-2rem))]'}`}>
      <div className="flex min-h-full flex-col">
        <header className="sticky top-0 z-10 flex items-start justify-between gap-4 border-b border-rule bg-white px-5 py-3.5">
          <h2 id={heading} className="text-lg font-bold">{title}</h2>
          <button onClick={onClose} aria-label={t('Close')} className="rounded-lg p-1 text-ink-2 hover:bg-canvas"><X className="size-5" /></button>
        </header>
        <div className="flex-1 p-5">{children}</div>
      </div>
    </dialog>
  );
}

export const FormDialog = ({ title, onClose, onSubmit, busy, action, wide, children }: {
  title: string; onClose: () => void; onSubmit: () => void; busy?: boolean; action?: string; wide?: boolean; children: ReactNode;
}) => {
  const { t } = useI18n();
  return (
    <Dialog title={title} onClose={onClose} wide={wide}>
      <form onSubmit={(e) => { e.preventDefault(); onSubmit(); }} className="space-y-4">
        {children}
        <div className="flex justify-end gap-2 pt-1">
          <Button onClick={onClose}>{t('Cancel')}</Button>
          <Button type="submit" look="primary" disabled={busy}>{action ?? t('Save')}</Button>
        </div>
      </form>
    </Dialog>
  );
};

// ---- status -----------------------------------------------------------------------------------------------------

const tones = {
  green: 'bg-green-tint text-green-ink', amber: 'bg-amber-tint text-amber-ink', red: 'bg-red-tint text-red-ink',
  violet: 'bg-violet-tint text-violet-deep', teal: 'bg-teal-soft text-teal-ink', grey: 'bg-[#e9edf3] text-ink-2',
};
export const Badge = ({ tone, children }: { tone: keyof typeof tones; children: ReactNode }) =>
  <span className={`inline-block rounded-full px-2 py-0.5 text-[12.5px] font-semibold whitespace-nowrap ${tones[tone]}`}>{children}</span>;

const statusTone: Record<RequestStatus, keyof typeof tones> = {
  DRAFT: 'grey', SUBMITTED: 'violet', RETURNED: 'amber', APPROVED: 'green', REJECTED: 'red', DISCARDED: 'grey',
};
export const StatusBadge = ({ status }: { status: RequestStatus }) => {
  const { t } = useI18n();
  return <Badge tone={statusTone[status]}>{t(status.charAt(0) + status.slice(1).toLowerCase())}</Badge>;
};

export const coverageLabel: Record<Coverage, string> = {
  PERMANENT: 'Filled', ACTING: 'Acting', TEMPORARY: 'Temporary', VACANT: 'Vacant', FROZEN: 'Frozen', ABOLISHED: 'Abolished',
};
const coverageTone: Record<Coverage, keyof typeof tones> = { PERMANENT: 'teal', ACTING: 'amber', TEMPORARY: 'amber', VACANT: 'red', FROZEN: 'grey', ABOLISHED: 'grey' };
export const CoverageBadge = ({ coverage }: { coverage: Coverage }) => {
  const { t } = useI18n();
  return <Badge tone={coverageTone[coverage]}>{t(coverageLabel[coverage])}</Badge>;
};

export const Issues = ({ list }: { list: string[] }) => list.length === 0 ? null : (
  <div role="alert" className="flex gap-2.5 rounded-lg border border-red-ink/30 bg-red-tint p-3 text-red-ink">
    <CircleAlert className="mt-0.5 size-4.5 shrink-0" />
    <ul className="space-y-1">{list.map((i) => <li key={i}>{i}</li>)}</ul>
  </div>
);

export const Loading = () => <p className="p-8 text-center text-ink-2" role="status">Loading…</p>;
export const Empty = ({ children }: { children: ReactNode }) => <p className="p-8 text-center text-ink-2">{children}</p>;

export const Page = ({ title, actions, children }: { title: string; actions?: ReactNode; children: ReactNode }) => (
  <div className="mx-auto max-w-[1400px] space-y-4 p-4 lg:p-6">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <h1 className="text-2xl font-bold tracking-tight">{title}</h1>
      <div className="flex flex-wrap items-center gap-2">{actions}</div>
    </div>
    {children}
  </div>
);

export const Tabs = <K extends string>({ tabs, value, onChange }: { tabs: [K, string][]; value: K; onChange: (k: K) => void }) => (
  <div role="tablist" className="flex gap-1 overflow-x-auto border-b border-rule">
    {tabs.map(([k, label]) => (
      <button key={k} role="tab" aria-selected={k === value} onClick={() => onChange(k)}
        className={`-mb-px border-b-2 px-3 py-2 font-semibold whitespace-nowrap ${k === value ? 'border-violet-deep text-violet-deep' : 'border-transparent text-ink-2 hover:text-ink'}`}>
        {label}
      </button>
    ))}
  </div>
);

export const Facts = ({ rows }: { rows: [string, ReactNode][] }) => (
  <dl className="grid grid-cols-[minmax(110px,auto)_1fr] gap-x-4 gap-y-1.5">
    {rows.map(([k, v]) => <div key={k} className="contents"><dt className="text-ink-2">{k}</dt><dd className="min-w-0 break-words">{v || '–'}</dd></div>)}
  </dl>
);

// ---- documents --------------------------------------------------------------------------------------------------

export function Documents({ list, base, onUpload, onRemove, busy }: {
  list: Attachment[]; base: string; onUpload?: (f: File) => void; onRemove?: (id: number) => void; busy?: boolean;
}) {
  const { t } = useI18n();
  const input = useRef<HTMLInputElement>(null);
  return (
    <div>
      <h3 className="mb-1.5 font-semibold">{t('Supporting documents')}</h3>
      {list.length > 0 && (
        <ul className="mb-2 divide-y divide-rule rounded-lg border border-rule">
          {list.map((a) => (
            <li key={a.id} className="flex items-center gap-2 px-3 py-2">
              <Paperclip className="size-4 shrink-0 text-ink-2" />
              <a href={`/api${base}/${a.id}`} className="link min-w-0 flex-1 truncate">{a.fileName}</a>
              <span className="text-[12.5px] text-ink-2">{Math.max(1, Math.round(a.sizeBytes / 1024))} KB</span>
              <a href={`/api${base}/${a.id}`} aria-label={`Download ${a.fileName}`} className="rounded p-1 text-ink-2 hover:bg-canvas"><Download className="size-4" /></a>
              {onRemove && <button type="button" onClick={() => onRemove(a.id)} aria-label={`Remove ${a.fileName}`} className="rounded p-1 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button>}
            </li>
          ))}
        </ul>
      )}
      {onUpload && (
        <>
          <input ref={input} type="file" accept=".pdf,.png,.jpg,.jpeg" className="hidden" aria-label="Choose a document"
            onChange={(e) => { const f = e.target.files?.[0]; if (f) onUpload(f); e.target.value = ''; }} />
          <Button onClick={() => input.current?.click()} disabled={busy}><Paperclip className="size-4" /> Attach a document</Button>
          <span className="ml-2 text-[12.5px] text-ink-2">PDF, PNG or JPEG, up to 10 MB</span>
        </>
      )}
      {!onUpload && list.length === 0 && <p className="text-ink-2">None attached.</p>}
    </div>
  );
}
