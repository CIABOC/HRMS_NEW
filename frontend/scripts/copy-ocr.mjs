// Copies the OCR engine and its English data into public/ocr, so that scans are read in the browser
// from this server: no personal data or request leaves the network.
import { copyFileSync, mkdirSync, readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const modules = join(root, 'node_modules');
const out = join(root, 'public', 'ocr');
mkdirSync(join(out, 'core'), { recursive: true });
mkdirSync(join(out, 'lang'), { recursive: true });

copyFileSync(join(modules, 'tesseract.js', 'dist', 'worker.min.js'), join(out, 'worker.min.js'));
const core = join(modules, 'tesseract.js-core');
for (const f of readdirSync(core).filter((n) => n.endsWith('lstm.wasm.js'))) copyFileSync(join(core, f), join(out, 'core', f));
copyFileSync(join(modules, '@tesseract.js-data', 'eng', '4.0.0_best_int', 'eng.traineddata.gz'), join(out, 'lang', 'eng.traineddata.gz'));
console.log('OCR files copied to public/ocr');
