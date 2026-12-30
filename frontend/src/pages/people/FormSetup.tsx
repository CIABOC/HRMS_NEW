import { Lock, Plus } from 'lucide-react';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { api, type DocumentType, type FieldType, type FormField, type FormSection } from '../../api';
import { useSave } from '../../lib';
import { AreaField, Badge, Button, CheckField, Empty, FormDialog, Loading, Page, SelectField, Tabs, TextField } from '../../ui';
import { useSheetForm } from './Sheet';
import { useDocumentTypes } from './Workspace';

const types: [FieldType, string][] = [
  ['TEXT', 'Short text'], ['TEXTAREA', 'Long text'], ['NUMBER', 'Number'], ['DATE', 'Date'], ['CHOICE', 'One of a list'],
  ['YES_NO', 'Yes or no'], ['EMAIL', 'E-mail'], ['PHONE', 'Telephone'],
];
const typeLabel = Object.fromEntries(types) as Record<FieldType, string>;

/** Where administrators change the personal data sheet form and the document checklist, without a new release. */
export default function FormSetup() {
  const [params, setParams] = useSearchParams();
  const tab = params.get('tab') === 'documents' ? 'documents' : 'form';
  return (
    <Page title="Personal file setup">
      <p className="text-ink-2">Changes apply at once to every personal file. Nothing is deleted: switch off what is no longer wanted, and the answers and documents already filed are kept.</p>
      <Tabs tabs={[['form', 'Data sheet form'], ['documents', 'Document checklist']]} value={tab} onChange={(k) => setParams(k === 'form' ? {} : { tab: k }, { replace: true })} />
      {tab === 'form' ? <FormEditor /> : <ChecklistEditor />}
    </Page>
  );
}

function FormEditor() {
  const form = useSheetForm();
  const [section, setSection] = useState<FormSection | 'new' | null>(null);
  const [field, setField] = useState<{ section: FormSection; field?: FormField } | null>(null);
  if (form.isPending) return <Loading />;
  if (form.isError) return <Empty>{form.error.message}</Empty>;
  return (
    <div className="space-y-4">
      <Button look="primary" onClick={() => setSection('new')}><Plus className="size-4" /> Add a section</Button>
      {form.data.map((s) => (
        <section key={s.id} className={`card p-4 ${s.active ? '' : 'opacity-60'}`}>
          <div className="mb-2 flex flex-wrap items-center gap-2">
            <h2 className="font-bold text-navy-deep">{s.titleEn}</h2>
            <Badge tone="grey">{s.kind === 'TABLE' ? 'Table of rows' : 'Single answers'}</Badge>
            {s.linksPersons && <Badge tone="gold">Each row is a person</Badge>}
            {!s.active && <Badge tone="grey">Switched off</Badge>}
            <span className="ml-auto text-[12.5px] text-ink-2">Order {s.sortOrder}</span>
            <Button look="quiet" className="!py-0.5" onClick={() => setSection(s)}>Edit section</Button>
            <Button look="quiet" className="!py-0.5" onClick={() => setField({ section: s })}><Plus className="size-4" /> Add a question</Button>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full">
              <thead><tr><th className="th">Question</th><th className="th">Code</th><th className="th">Answer</th><th className="th">Found in scans by</th><th className="th"><span className="sr-only">Actions</span></th></tr></thead>
              <tbody>{s.fields.map((f) => (
                <tr key={f.id} className={`hover:bg-canvas ${f.active ? '' : 'text-ink-2 line-through'}`}>
                  <td className="td">{f.labelEn}{f.required && <span className="text-red-ink"> *</span>}{f.core && <span title="Kept on the person record" className="ml-1.5 inline-flex items-center gap-0.5 rounded-full bg-navy-tint px-1.5 text-[11px] font-semibold text-navy-deep no-underline"><Lock className="size-3" /> Person record</span>}</td>
                  <td className="td font-mono text-[12.5px]">{f.code}</td>
                  <td className="td">{typeLabel[f.fieldType]}{f.fieldType === 'CHOICE' && <span className="text-ink-2">: {f.options.join(', ')}</span>}</td>
                  <td className="td text-ink-2">{f.scanLabels.join(' · ') || <i>its label</i>}{f.showIfField && <span className="block text-[12px] text-gold-ink">Shown when {form.data.flatMap((x) => x.fields).find((x) => x.code === f.showIfField)?.labelEn ?? f.showIfField} is {f.showIfValues.join(' or ')}</span>}</td>
                  <td className="td num"><Button look="quiet" className="!py-0" onClick={() => setField({ section: s, field: f })}>Edit</Button></td>
                </tr>
              ))}</tbody>
            </table>
          </div>
        </section>
      ))}
      {section && <SectionDialog section={section === 'new' ? undefined : section} next={(form.data.at(-1)?.sortOrder ?? 0) + 1} onClose={() => setSection(null)} />}
      {field && <FieldDialog section={field.section} field={field.field} onClose={() => setField(null)} />}
    </div>
  );
}

function SectionDialog({ section, next, onClose }: { section?: FormSection; next: number; onClose: () => void }) {
  const [f, setF] = useState({
    code: section?.code ?? '', titleEn: section?.titleEn ?? '', titleSi: section?.titleSi ?? '', titleTa: section?.titleTa ?? '',
    kind: section?.kind ?? 'FIELDS', linksPersons: section?.linksPersons ?? false, relationship: section?.relationship ?? '',
    help: section?.help ?? '', sortOrder: section?.sortOrder ?? next, active: section?.active ?? true,
  });
  const save = useSave(() => (section ? api.put('/person-form/sections/' + section.id, f) : api.post('/person-form/sections', f)), 'Section saved.', onClose);
  return (
    <FormDialog title={section ? `Edit section: ${section.titleEn}` : 'Add a section'} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} wide>
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="Code" required disabled={!!section} pattern="[a-z][a-z0-9_]*" maxLength={60} hint="Small letters, digits and _. Fixed once created." value={f.code} onChange={(e) => setF({ ...f, code: e.target.value })} />
        <TextField label="Display order" type="number" required value={f.sortOrder} onChange={(e) => setF({ ...f, sortOrder: Number(e.target.value) })} />
        <TextField label="Title in English" required maxLength={200} wrap="sm:col-span-2" value={f.titleEn} onChange={(e) => setF({ ...f, titleEn: e.target.value })} />
        <TextField label="Title in Sinhala" lang="si" maxLength={200} value={f.titleSi} onChange={(e) => setF({ ...f, titleSi: e.target.value })} />
        <TextField label="Title in Tamil" lang="ta" maxLength={200} value={f.titleTa} onChange={(e) => setF({ ...f, titleTa: e.target.value })} />
        <SelectField label="Answers" disabled={!!section} value={f.kind} onChange={(e) => setF({ ...f, kind: e.target.value as 'FIELDS' | 'TABLE', linksPersons: e.target.value === 'TABLE' && f.linksPersons })}>
          <option value="FIELDS">Single answers</option><option value="TABLE">A table with any number of rows</option>
        </SelectField>
        {f.kind === 'TABLE' && <TextField label="Relationship of each row" maxLength={60} placeholder="For example: Spouse" hint="Used when the rows are family members and have no relationship column." value={f.relationship} onChange={(e) => setF({ ...f, relationship: e.target.value })} />}
      </div>
      {f.kind === 'TABLE' && <CheckField label="Each row is a family member, kept as a person of their own" disabled={!!section} checked={f.linksPersons} onChange={(e) => setF({ ...f, linksPersons: e.target.checked })} />}
      <TextField label="Help shown under the title" maxLength={500} value={f.help} onChange={(e) => setF({ ...f, help: e.target.value })} />
      <CheckField label="In use: shown on the data sheet" checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />
    </FormDialog>
  );
}

function FieldDialog({ section, field, onClose }: { section: FormSection; field?: FormField; onClose: () => void }) {
  const [f, setF] = useState({
    sectionId: section.id, code: field?.code ?? '', labelEn: field?.labelEn ?? '', labelSi: field?.labelSi ?? '', labelTa: field?.labelTa ?? '',
    fieldType: field?.fieldType ?? 'TEXT' as FieldType, options: (field?.options ?? []).join('\n'), required: field?.required ?? false,
    scanLabels: (field?.scanLabels ?? []).join('\n'), help: field?.help ?? '', sortOrder: field?.sortOrder ?? (section.fields.at(-1)?.sortOrder ?? 0) + 1,
    active: field?.active ?? true, showIfField: field?.showIfField ?? '', showIfValues: field?.showIfValues ?? [] as string[],
  });
  const body = { ...f, options: f.options.split('\n'), scanLabels: f.scanLabels.split('\n'), showIfField: f.showIfField || null };
  const form = useSheetForm();
  // A question may depend on a question with choices beside it: in the same table, or anywhere outside tables.
  const candidates = (form.data ?? []).filter((s) => (section.kind === 'TABLE' ? s.id === section.id : s.kind === 'FIELDS'))
    .flatMap((s) => s.fields).filter((x) => x.code !== field?.code && (x.fieldType === 'CHOICE' || x.fieldType === 'YES_NO'));
  const source = candidates.find((x) => x.code === f.showIfField);
  const choices = source ? (source.fieldType === 'YES_NO' ? ['Yes', 'No'] : source.options) : [];
  const save = useSave(() => (field ? api.put('/person-form/fields/' + field.id, body) : api.post('/person-form/fields', body)), 'Question saved.', onClose);
  const core = !!field?.core;
  return (
    <FormDialog title={field ? `Edit question: ${field.labelEn}` : `Add a question to ${section.titleEn}`} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} wide>
      {core && <p className="flex items-center gap-1.5 rounded-lg bg-navy-tint px-3 py-2 text-navy-deep"><Lock className="size-4" /> This answer is kept on the person record, so its kind stays the same and it stays in use.</p>}
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="Code" required disabled={!!field} pattern="[a-z][a-z0-9_]*" maxLength={60} hint="Small letters, digits and _. Answers are stored under it, so it is fixed once created." value={f.code} onChange={(e) => setF({ ...f, code: e.target.value })} />
        <SelectField label="Kind of answer" disabled={core} value={f.fieldType} onChange={(e) => setF({ ...f, fieldType: e.target.value as FieldType })}>
          {types.map(([k, label]) => <option key={k} value={k}>{label}</option>)}
        </SelectField>
        <TextField label="Question in English" required maxLength={200} wrap="sm:col-span-2" value={f.labelEn} onChange={(e) => setF({ ...f, labelEn: e.target.value })} />
        <TextField label="Question in Sinhala" lang="si" maxLength={200} value={f.labelSi} onChange={(e) => setF({ ...f, labelSi: e.target.value })} />
        <TextField label="Question in Tamil" lang="ta" maxLength={200} value={f.labelTa} onChange={(e) => setF({ ...f, labelTa: e.target.value })} />
      </div>
      {f.fieldType === 'CHOICE' && <AreaField label="Choices, one per line" required rows={4} value={f.options} onChange={(e) => setF({ ...f, options: e.target.value })} />}
      {section.kind === 'FIELDS' && <AreaField label="Words printed beside the box on the paper form, one per line" rows={2}
        hint="Used to find this answer when a scanned sheet is read. If empty, the English question is used." value={f.scanLabels} onChange={(e) => setF({ ...f, scanLabels: e.target.value })} />}
      <TextField label="Help shown under the box" maxLength={500} value={f.help} onChange={(e) => setF({ ...f, help: e.target.value })} />
      {!core && (
        <div className="rounded-xl bg-canvas p-3">
          <SelectField label="Show only when" value={f.showIfField} onChange={(e) => setF({ ...f, showIfField: e.target.value, showIfValues: [] })}>
            <option value="">Always shown</option>
            {candidates.map((x) => <option key={x.code} value={x.code}>{x.labelEn}</option>)}
          </SelectField>
          {source && (
            <fieldset className="mt-2">
              <legend className="mb-1 font-semibold">…is answered</legend>
              <div className="flex flex-wrap gap-x-4 gap-y-1">
                {choices.map((c) => <CheckField key={c} label={c} checked={f.showIfValues.includes(c)}
                  onChange={(e) => setF({ ...f, showIfValues: e.target.checked ? [...f.showIfValues, c] : f.showIfValues.filter((v) => v !== c) })} />)}
              </div>
              <p className="mt-1 text-[12.5px] text-ink-2">At other times the question is hidden and any answer to it is not kept.</p>
            </fieldset>
          )}
        </div>
      )}
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="Display order" type="number" required value={f.sortOrder} onChange={(e) => setF({ ...f, sortOrder: Number(e.target.value) })} />
      </div>
      <CheckField label="Required" checked={f.required} onChange={(e) => setF({ ...f, required: e.target.checked })} />
      <CheckField label="In use: shown on the data sheet" disabled={core} checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />
    </FormDialog>
  );
}

function ChecklistEditor() {
  const list = useDocumentTypes();
  const [edit, setEdit] = useState<DocumentType | 'new' | null>(null);
  if (list.isPending) return <Loading />;
  if (list.isError) return <Empty>{list.error.message}</Empty>;
  const top = list.data.filter((d) => d.parentId === null);
  const row = (d: DocumentType, child: boolean) => (
    <tr key={d.id} className={`hover:bg-canvas ${d.active ? '' : 'text-ink-2 line-through'}`}>
      <td className={`td font-semibold ${child ? 'pl-8' : ''}`}>{d.code}</td>
      <td className="td">{d.nameEn}</td>
      <td className="td">{d.required ? <Badge tone="gold">Needed</Badge> : <span className="text-ink-2">When relevant</span>}</td>
      <td className="td">{d.fileFormat === 'PDF' ? <Badge tone="blue">PDF</Badge> : <span className="text-ink-2">PDF or image</span>}</td>
      <td className="td">{d.restricted ? <Badge tone="red">Restricted</Badge> : <span className="text-ink-2">Personal file viewers</span>}</td>
      <td className="td num">{d.sortOrder}</td>
      <td className="td num"><Button look="quiet" className="!py-0" onClick={() => setEdit(d)}>Edit</Button></td>
    </tr>
  );
  return (
    <div className="space-y-3">
      <Button look="primary" onClick={() => setEdit('new')}><Plus className="size-4" /> Add a document</Button>
      <div className="card overflow-x-auto">
        <table className="w-full">
          <thead><tr><th className="th">No.</th><th className="th">Document</th><th className="th">In every file</th><th className="th">Stored as</th><th className="th">Who can see it</th><th className="th num">Order</th><th className="th"><span className="sr-only">Actions</span></th></tr></thead>
          <tbody>{top.map((d) => [row(d, false), ...list.data.filter((c) => c.parentId === d.id).map((c) => row(c, true))])}</tbody>
        </table>
      </div>
      {edit && <DocumentTypeDialog item={edit === 'new' ? undefined : edit} headings={top} onClose={() => setEdit(null)} />}
    </div>
  );
}

function DocumentTypeDialog({ item, headings, onClose }: { item?: DocumentType; headings: DocumentType[]; onClose: () => void }) {
  const [f, setF] = useState({
    code: item?.code ?? '', nameEn: item?.nameEn ?? '', nameSi: item?.nameSi ?? '', nameTa: item?.nameTa ?? '', parentId: item?.parentId ?? null as number | null,
    required: item?.required ?? false, help: item?.help ?? '', sortOrder: item?.sortOrder ?? 0, active: item?.active ?? true,
    fileFormat: item?.fileFormat ?? 'PDF' as DocumentType['fileFormat'], restricted: item?.restricted ?? false,
  });
  const save = useSave(() => (item ? api.put('/person-form/document-types/' + item.id, f) : api.post('/person-form/document-types', f)), 'Checklist saved.', onClose);
  return (
    <FormDialog title={item ? `Edit: ${item.nameEn}` : 'Add a document to the checklist'} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending} wide>
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label="Number" required disabled={!!item} maxLength={30} placeholder="For example 28 or 26.10" hint="Fixed once created." value={f.code} onChange={(e) => setF({ ...f, code: e.target.value })} />
        <SelectField label="Under the heading" value={f.parentId ?? ''} onChange={(e) => setF({ ...f, parentId: e.target.value ? Number(e.target.value) : null })}>
          <option value="">None: a heading of its own</option>
          {headings.filter((h) => h.id !== item?.id).map((h) => <option key={h.id} value={h.id}>{h.code} {h.nameEn}</option>)}
        </SelectField>
        <TextField label="Name in English" required maxLength={250} wrap="sm:col-span-2" value={f.nameEn} onChange={(e) => setF({ ...f, nameEn: e.target.value })} />
        <TextField label="Name in Sinhala" lang="si" maxLength={250} value={f.nameSi} onChange={(e) => setF({ ...f, nameSi: e.target.value })} />
        <TextField label="Name in Tamil" lang="ta" maxLength={250} value={f.nameTa} onChange={(e) => setF({ ...f, nameTa: e.target.value })} />
        <TextField label="Display order" type="number" required value={f.sortOrder} onChange={(e) => setF({ ...f, sortOrder: Number(e.target.value) })} />
      </div>
      <TextField label="Help" maxLength={500} value={f.help} onChange={(e) => setF({ ...f, help: e.target.value })} />
      <SelectField label="Stored as" value={f.fileFormat} onChange={(e) => setF({ ...f, fileFormat: e.target.value as DocumentType['fileFormat'] })}
        hint="PDF: a scanned PNG or JPEG page is turned into a PDF when it is uploaded.">
        <option value="PDF">PDF</option><option value="PDF_OR_IMAGE">PDF or image, kept as uploaded</option>
      </SelectField>
      <CheckField label="Restricted: only users allowed to see restricted documents can open or file it (for example medical or disciplinary records)" checked={f.restricted} onChange={(e) => setF({ ...f, restricted: e.target.checked })} />
      <CheckField label="Needed in every personal file" checked={f.required} onChange={(e) => setF({ ...f, required: e.target.checked })} />
      <CheckField label="In use: documents can be filed under it" checked={f.active} onChange={(e) => setF({ ...f, active: e.target.checked })} />
    </FormDialog>
  );
}
