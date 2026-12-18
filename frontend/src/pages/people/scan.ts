import type { FormField, FormSection } from '../../api';

/**
 * Reads scanned pages in the browser. The OCR engine and its language data are served by this application
 * (see scripts/copy-ocr.mjs), so no page or text leaves the network.
 */
export async function readPages(files: File[], onProgress: (share: number, status: string) => void): Promise<string> {
  const { createWorker } = await import('tesseract.js');
  let page = 0;
  const worker = await createWorker('eng', 1, {
    workerPath: '/ocr/worker.min.js',
    corePath: '/ocr/core',
    langPath: '/ocr/lang',
    workerBlobURL: false,
    logger: (m: { status: string; progress: number }) => {
      if (m.status === 'recognizing text') onProgress((page + m.progress) / files.length, `Reading page ${page + 1} of ${files.length}`);
      else onProgress(page / files.length, 'Preparing the reader');
    },
  });
  try {
    const texts: string[] = [];
    for (; page < files.length; page++) texts.push((await worker.recognize(files[page])).data.text);
    onProgress(1, 'Done');
    return texts.join('\n');
  } finally {
    await worker.terminate();
  }
}

export interface Suggestion { value: string; line: string }

const compact = (s: string) => s.toLowerCase().replace(/[^a-z0-9]/g, '');
/** Box lines and cage marks on the paper form come through as these characters. */
const noise = (s: string) => s.replace(/[|[\]{}_~]/g, ' ').replace(/\s+/g, ' ').trim();

/** The text after a label on the same line, found even when the OCR spaced or punctuated the label differently. */
function after(line: string, label: string): string | null {
  const target = compact(label);
  if (!target) return null;
  const at = compact(line).indexOf(target);
  if (at < 0) return null;
  let seen = 0;
  let cut = line.length;
  for (let i = 0; i < line.length; i++) {
    if (/[a-z0-9]/i.test(line[i])) seen++;
    if (seen === at + target.length) { cut = i + 1; break; }
  }
  return noise(line.slice(cut)).replace(/^[\s:.\-–]+/, '').trim();
}

/** Turns what was read into an answer of the right kind, or nothing when it does not look like one. */
function tidy(field: FormField, raw: string): string | null {
  const text = noise(raw);
  if (!text) return null;
  switch (field.fieldType) {
    case 'DATE': {
      const d = text.replace(/[^0-9]/g, '');
      const m = d.match(/(19|20)\d{2}(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])/);
      return m ? `${m[0].slice(0, 4)}-${m[0].slice(4, 6)}-${m[0].slice(6, 8)}` : null;
    }
    case 'NUMBER': {
      const m = text.replace(/,/g, '').match(/\d+(\.\d+)?/);
      return m ? m[0] : null;
    }
    case 'EMAIL': {
      const m = text.replace(/\s/g, '').match(/[^@\s]+@[^@\s]+\.[a-z]{2,}/i);
      return m ? m[0].toLowerCase() : null;
    }
    case 'PHONE': {
      const d = text.replace(/[^0-9+]/g, '');
      return d.length >= 7 ? d : null;
    }
    case 'CHOICE':
    case 'YES_NO': {
      // The paper prints every choice, so a choice can only be taken when the line shows exactly one of them.
      const options = field.fieldType === 'YES_NO' ? ['Yes', 'No'] : field.options;
      const found = options.filter((o) => new RegExp(`\\b${o.replace(/[.*+?^${}()|[\]\\/]/g, '\\$&')}\\b`, 'i').test(text));
      return found.length === 1 ? found[0] : null;
    }
    default: {
      if (field.core === 'NIC_NO') {
        const m = text.replace(/[\s-]/g, '').match(/\d{12}|\d{9}[VX]/i);
        return m ? m[0].toUpperCase() : null;
      }
      // Empty boxes are read as runs of short marks such as "= = ll TT": that is not an answer.
      if ((raw.match(/[=—;~"«»*#%^`<>]/g) ?? []).length >= 2) return null;
      let value = text;
      // Letters written one to a box come through spaced out: P E R E R A.
      const spaced = value.split(' ');
      if (spaced.length >= 3 && spaced.every((t) => t.length === 1)) value = spaced.join('');
      if (field.core === 'INITIALS') return /^([a-z]\.?\s*){1,8}$/i.test(value) ? value.toUpperCase() : null;
      const tokens = value.split(' ');
      if (tokens.length > 1 && value.replace(/ /g, '').length / tokens.length < 2.5) return null;
      return /[a-z0-9]{2,}/i.test(value) ? value.toUpperCase() : null;
    }
  }
}

/**
 * Finds each question of the form in the scanned text by the words printed beside its box (its scan labels, or else
 * its English label), and takes what is written after them on the same line or on the next one.
 */
export function suggest(text: string, sections: FormSection[]): Record<string, Suggestion> {
  const lines = text.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
  const fields = sections.filter((s) => s.active && s.kind === 'FIELDS').flatMap((s) => s.fields.filter((f) => f.active));
  const labelsOf = (f: FormField) => (f.scanLabels.length ? f.scanLabels : [f.labelEn]);
  const isLabel = (line: string) => fields.some((f) => labelsOf(f).some((l) => compact(l).length > 3 && compact(line).includes(compact(l))));
  const out: Record<string, Suggestion> = {};
  for (const f of fields) {
    search: for (const label of labelsOf(f).sort((a, b) => b.length - a.length)) {
      for (let i = 0; i < lines.length; i++) {
        const rest = after(lines[i], label);
        if (rest === null) continue;
        let value = tidy(f, rest);
        if (value === null && i + 1 < lines.length && !isLabel(lines[i + 1])) value = tidy(f, lines[i + 1]);
        if (value !== null) {
          out[f.code] = { value, line: lines[i] };
          break search;
        }
      }
    }
  }
  return out;
}
