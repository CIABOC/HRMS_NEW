import { useQuery } from '@tanstack/react-query';
import { Plus, ScanLine, Trash2 } from 'lucide-react';
import { useId, type ReactNode } from 'react';
import { api, type FileData, type FormField, type FormSection } from '../../api';
import { useI18n, type Lang } from '../../i18n';
import { showDate } from '../../lib';
import { Button, DateInput } from '../../ui';

/** The personal data sheet form, as the administrators have set it up. */
export const useSheetForm = () => useQuery({ queryKey: ['person-form'], queryFn: () => api.get<FormSection[]>('/person-form') });

export const emptySheet = (): FileData => ({ fields: {}, tables: {} });

export const fieldLabel = (f: FormField, lang: Lang) => (lang === 'si' ? f.labelSi : lang === 'ta' ? f.labelTa : null) ?? f.labelEn;
export const sectionTitle = (s: FormSection, lang: Lang) => (lang === 'si' ? s.titleSi : lang === 'ta' ? s.titleTa : null) ?? s.titleEn;

/** Whether a question is shown, given the answers beside it. */
export const visible = (f: FormField, values: Record<string, string>) =>
  !f.showIfField || f.showIfValues.some((v) => v.toLowerCase() === (values[f.showIfField!] ?? '').toLowerCase());

/** Shows an answer as people read it. */
export function shown(f: FormField, v: string | undefined) {
  if (!v) return '';
  return f.fieldType === 'DATE' ? showDate(v) : v;
}

/** Fills in the data sheet. Answers suggested by a scan are marked until someone changes or accepts them. */
export function SheetEditor({ sections, value, onChange, fromScan = {} }: {
  sections: FormSection[]; value: FileData; onChange: (v: FileData) => void; fromScan?: Record<string, string>;
}) {
  const { lang } = useI18n();
  const setField = (code: string, v: string) => onChange({ ...value, fields: { ...value.fields, [code]: v } });
  const setRows = (code: string, rows: Record<string, string>[]) => onChange({ ...value, tables: { ...value.tables, [code]: rows } });
  return (
    <div className="space-y-4">
      {sections.filter((s) => s.active && s.fields.some((f) => f.active)).map((s) => (
        <fieldset key={s.id} className="card p-4">
          <legend className="sr-only">{sectionTitle(s, lang)}</legend>
          <h3 className="mb-0.5 font-bold text-navy-deep">{sectionTitle(s, lang)}</h3>
          {s.help && <p className="mb-2 text-[12.5px] text-ink-2">{s.help}</p>}
          {s.kind === 'FIELDS'
            ? (
              <div className="mt-2 grid gap-x-4 gap-y-3 sm:grid-cols-2 xl:grid-cols-3">
                {s.fields.filter((f) => f.active && visible(f, value.fields)).map((f) => (
                  <Answer key={f.id} field={f} label={fieldLabel(f, lang)} value={value.fields[f.code] ?? ''} onChange={(v) => setField(f.code, v)}
                    scanned={fromScan[f.code]} wide={f.fieldType === 'TEXTAREA'} />
                ))}
              </div>
            )
            : <Rows section={s} rows={value.tables[s.code] ?? []} onChange={(rows) => setRows(s.code, rows)} />}
        </fieldset>
      ))}
    </div>
  );
}

function Answer({ field: f, label, value, onChange, scanned, wide, bare }: {
  field: FormField; label: string; value: string; onChange: (v: string) => void; scanned?: string; wide?: boolean; bare?: boolean;
}) {
  const id = useId();
  const mark = scanned !== undefined && scanned === value;
  const ring = mark ? 'ring-2 ring-gold-bright bg-gold-tint' : '';
  let input: ReactNode;
  const common = { id, required: f.required, 'aria-label': bare ? label : undefined };
  switch (f.fieldType) {
    case 'TEXTAREA':
      input = <textarea {...common} rows={2} className={`input ${ring}`} value={value} onChange={(e) => onChange(e.target.value)} />;
      break;
    case 'DATE':
      input = <DateInput {...common} className={ring} value={value} onChange={(e) => onChange(e.target.value)} />;
      break;
    case 'CHOICE':
    case 'YES_NO': {
      const options = f.fieldType === 'YES_NO' ? ['Yes', 'No'] : f.options;
      input = options.length > 6 || bare
        ? (
          <select {...common} className={`input ${ring}`} value={value} onChange={(e) => onChange(e.target.value)}>
            <option value="">–</option>{options.map((o) => <option key={o}>{o}</option>)}
          </select>
        )
        : (
          <div role="radiogroup" aria-labelledby={id + 'l'} className={`flex flex-wrap gap-1.5 rounded-lg ${mark ? 'p-1 ' + ring : ''}`}>
            {options.map((o) => (
              <button key={o} type="button" role="radio" aria-checked={value === o} onClick={() => onChange(value === o ? '' : o)}
                className={`rounded-full border px-3 py-1 text-[13px] font-semibold ${value === o ? 'border-navy-deep bg-navy-deep text-white' : 'border-[#c9cfdc] bg-white text-ink hover:border-gold-bar'}`}>
                {o}
              </button>
            ))}
          </div>
        );
      break;
    }
    default:
      input = <input {...common} type={f.fieldType === 'EMAIL' ? 'email' : f.fieldType === 'PHONE' ? 'tel' : 'text'}
        inputMode={f.fieldType === 'NUMBER' ? 'decimal' : undefined} className={`input ${ring} ${f.core === 'NIC_NO' ? 'uppercase' : ''}`}
        value={value} onChange={(e) => onChange(e.target.value)} />;
  }
  if (bare) return input;
  return (
    <div className={wide ? 'sm:col-span-2 xl:col-span-3' : ''}>
      <label id={id + 'l'} htmlFor={id} className="mb-1 flex items-center gap-1.5 font-semibold">
        {label}{f.required && <span className="text-red-ink" aria-label="required">*</span>}
        {mark && <span className="inline-flex items-center gap-0.5 rounded-full bg-gold-soft px-1.5 text-[11px] font-bold text-gold-ink"><ScanLine className="size-3" /> from scan, check</span>}
      </label>
      {input}
      {f.help && <p className="mt-1 text-[12.5px] text-ink-2">{f.help}</p>}
    </div>
  );
}

function Rows({ section, rows, onChange }: { section: FormSection; rows: Record<string, string>[]; onChange: (rows: Record<string, string>[]) => void }) {
  const { lang } = useI18n();
  const fields = section.fields.filter((f) => f.active);
  return (
    <div className="mt-2">
      {rows.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[600px]">
            <thead><tr>{fields.map((f) => <th key={f.id} className="th">{fieldLabel(f, lang)}{f.required && <span className="text-red-ink"> *</span>}</th>)}<th className="th"><span className="sr-only">Remove</span></th></tr></thead>
            <tbody>{rows.map((r, i) => (
              <tr key={i}>
                {fields.map((f) => (
                  <td key={f.id} className="td !px-1.5">
                    {!visible(f, r) ? <span className="block text-center text-ink-2" aria-label={`${fieldLabel(f, lang)}: does not apply`}>–</span> : <Answer bare field={f} label={`${fieldLabel(f, lang)}, row ${i + 1}`} value={r[f.code] ?? ''} onChange={(v) => onChange(rows.map((x, j) => (j === i ? { ...x, [f.code]: v } : x)))} />}
                  </td>
                ))}
                <td className="td !px-1 text-right"><button type="button" aria-label={`Remove row ${i + 1}`} onClick={() => onChange(rows.filter((_, j) => j !== i))} className="rounded p-1.5 text-red-ink hover:bg-red-tint"><Trash2 className="size-4" /></button></td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      )}
      <Button className="mt-2" onClick={() => onChange([...rows, {}])}><Plus className="size-4" /> Add a row</Button>
      {section.linksPersons && rows.length > 0 && <p className="mt-1.5 text-[12.5px] text-ink-2">Each row is kept as a person of their own, with a person number, linked to this file.</p>}
    </div>
  );
}

/** The data sheet as read, without empty sections. */
export function SheetView({ sections, data }: { sections: FormSection[]; data: FileData }) {
  const { lang } = useI18n();
  const shownSections = sections.filter((s) => (s.kind === 'FIELDS' ? s.fields.some((f) => data.fields[f.code]) : (data.tables[s.code] ?? []).length > 0));
  if (shownSections.length === 0) return <p className="text-ink-2">Nothing has been entered yet.</p>;
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      {shownSections.map((s) => (
        <section key={s.id} className={`card p-4 ${s.kind === 'TABLE' ? 'lg:col-span-2' : ''}`}>
          <h3 className="mb-2 font-bold text-navy-deep">{sectionTitle(s, lang)}</h3>
          {s.kind === 'FIELDS' ? (
            <dl className="grid grid-cols-[minmax(140px,auto)_1fr] gap-x-4 gap-y-1.5">
              {s.fields.filter((f) => data.fields[f.code]).map((f) => (
                <div key={f.id} className="contents"><dt className="text-ink-2">{fieldLabel(f, lang)}</dt><dd className="min-w-0 break-words whitespace-pre-line">{shown(f, data.fields[f.code])}</dd></div>
              ))}
            </dl>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full">
                <thead><tr>{s.fields.map((f) => <th key={f.id} className="th">{fieldLabel(f, lang)}</th>)}</tr></thead>
                <tbody>{(data.tables[s.code] ?? []).map((r, i) => <tr key={i}>{s.fields.map((f) => <td key={f.id} className="td">{shown(f, r[f.code])}</td>)}</tr>)}</tbody>
              </table>
            </div>
          )}
        </section>
      ))}
    </div>
  );
}
