import { Languages } from 'lucide-react';
import { useI18n, type Lang } from '../i18n';

const languages: [Lang, string, string][] = [['en', 'EN', 'English'], ['si', 'සිං', 'සිංහල'], ['ta', 'தமி', 'தமிழ்']];

/** English, Sinhala and Tamil, always one click away. */
export function LanguageSwitch() {
  const { t, lang, setLang } = useI18n();
  return (
    <div role="group" aria-label={t('Language')} className="flex items-center rounded-lg border border-rule bg-canvas p-0.5">
      <Languages className="mx-1.5 hidden size-4 text-ink-2 sm:block" aria-hidden />
      {languages.map(([code, short, name]) => (
        <button key={code} type="button" onClick={() => setLang(code)} aria-pressed={lang === code} title={name} lang={code}
          className={`rounded-md px-2 py-1 text-[13px] font-semibold ${lang === code ? 'bg-navy-deep text-white shadow-sm' : 'text-ink-2 hover:text-ink'}`}>
          <span aria-hidden>{short}</span><span className="sr-only">{name}</span>
        </button>
      ))}
    </div>
  );
}
