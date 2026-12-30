import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, BriefcaseBusiness, CalendarClock, CheckCircle2, FileText, Users } from 'lucide-react';
import { useState, type FormEvent, type ReactNode } from 'react';
import { Link, Route, Routes, useParams } from 'react-router-dom';
import { api, ApiError, type ApplicationReceipt, type PublicVacancy } from '../../api';
import { LanguageSwitch } from '../../components/LanguageSwitch';
import { CommissionName } from '../Login';
import { useI18n } from '../../i18n';
import { showDate, today } from '../../lib';
import { AreaField, Button, Empty, Issues, Loading, SelectField, TextField } from '../../ui';

/**
 * The public careers page. Anyone can open it without signing in: it lists the vacancies CIABOC has published and takes
 * applications with a CV. The CIABOC website links here, or reads /api/public/vacancies to show the list on its own pages.
 */
export default function Careers() {
  const { t } = useI18n();
  return (
    <div className="flex min-h-dvh flex-col bg-canvas">
      <header className="bg-white">
        <div className="mx-auto flex max-w-5xl items-center gap-3 px-4 py-3">
          <Link to="/careers" className="flex min-w-0 items-center gap-3">
            <img src="/ciaboc-logo.png" alt="CIABOC" className="h-14 w-auto" />
            <CommissionName className="hidden min-w-0 text-navy-night sm:block" />
          </Link>
          <div className="ml-auto"><LanguageSwitch /></div>
        </div>
      </header>
      <div className="on-dark bg-navy-deep text-white">
        <div className="mx-auto max-w-5xl px-4">
          <Link to="/careers" className="inline-block border-b-[3px] border-gold py-3 font-bold">{t('Careers')}</Link>
        </div>
      </div>
      <div className="on-dark bg-navy text-white">
        <div className="mx-auto max-w-5xl px-4 py-8">
          <p className="text-[28px] leading-tight font-extrabold sm:text-[34px]">{t('Careers at CIABOC')}</p>
          <p className="mt-1 text-[17px] font-semibold text-gold">{t('Join us in building a corruption-free Sri Lanka')}</p>
        </div>
      </div>
      <main id="main" className="mx-auto w-full max-w-5xl flex-1 p-4 lg:py-8">
        <Routes>
          <Route path="/careers" element={<List />} />
          <Route path="/careers/:advertNo" element={<Vacancy />} />
        </Routes>
      </main>
      <footer className="border-t border-rule bg-white py-4 text-center text-[12.5px] text-ink-2">
        {t('Applications are accepted only through this page or as stated in the official advertisement.')}
      </footer>
    </div>
  );
}

const useDesignation = () => {
  const { lang } = useI18n();
  return (v: PublicVacancy) => (lang === 'si' ? v.designationSi : lang === 'ta' ? v.designationTa : null) ?? v.designationEn;
};

const daysLeft = (closing: string) => Math.round((Date.parse(closing) - Date.parse(today())) / 86_400_000);

function Closing({ date }: { date: string }) {
  const { t } = useI18n();
  const left = daysLeft(date);
  return (
    <span className={`inline-flex items-center gap-1.5 ${left <= 3 ? 'font-semibold text-red-ink' : 'text-ink-2'}`}>
      <CalendarClock className="size-4" /> {t('Closes')} {showDate(date)}
      {left === 0 ? ` (${t('today')})` : left > 0 && left <= 14 ? ` (${left} ${t('days left')})` : ''}
    </span>
  );
}

function List() {
  const { t } = useI18n();
  const designation = useDesignation();
  const list = useQuery({ queryKey: ['public-vacancies'], queryFn: () => api.get<PublicVacancy[]>('/public/vacancies') });
  return (
    <div className="space-y-5">
      <div>
        <h1 className="text-xl font-bold tracking-tight">{t('Vacancies')}</h1>
        <span className="heading-bar" aria-hidden />
        <p className="mt-3 text-ink-2">{t('Read the requirements carefully before applying. You need a CV in PDF format.')}</p>
      </div>
      {list.isPending ? <Loading /> : list.isError ? <Empty>{list.error.message}</Empty> : list.data.length === 0 ? (
        <div className="card p-10 text-center">
          <BriefcaseBusiness className="mx-auto size-10 text-gold-bar" />
          <p className="mt-3 font-semibold">{t('There are no open vacancies at the moment.')}</p>
          <p className="text-ink-2">{t('Please check again later.')}</p>
        </div>
      ) : (
        <ul className="grid gap-4 md:grid-cols-2">
          {list.data.map((v) => (
            <li key={v.advertNo} className="card flex flex-col gap-3 p-5">
              <div>
                <p className="text-[12.5px] font-semibold tracking-wide text-gold-ink">{v.advertNo}</p>
                <h2 className="text-lg font-bold text-navy-deep">{v.title}</h2>
                <p className="text-ink-2">{designation(v)}{v.grade ? `, ${v.grade}` : ''}</p>
              </div>
              <div className="flex flex-wrap gap-x-4 gap-y-1 text-[13.5px]">
                <span className="inline-flex items-center gap-1.5 text-ink-2"><Users className="size-4" /> {v.posts} {t(v.posts === 1 ? 'post' : 'posts')}</span>
                <Closing date={v.closingDate} />
              </div>
              <Link to={`/careers/${v.advertNo}`} className="mt-auto inline-flex w-fit items-center rounded-md px-4 py-2 bg-gold font-semibold text-navy-night shadow-sm hover:bg-gold-bar">
                {t('View and apply')}
              </Link>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section>
      <h2 className="mb-1.5 font-bold text-navy-deep">{title}</h2>
      <div className="whitespace-pre-line">{children}</div>
    </section>
  );
}

function Vacancy() {
  const { t } = useI18n();
  const designation = useDesignation();
  const { advertNo } = useParams();
  const [receipt, setReceipt] = useState<ApplicationReceipt | null>(null);
  const v = useQuery({ queryKey: ['public-vacancy', advertNo], queryFn: () => api.get<PublicVacancy>('/public/vacancies/' + advertNo), retry: false });
  const back = <Link to="/careers" className="link inline-flex items-center gap-1"><ArrowLeft className="size-4" /> {t('All vacancies')}</Link>;
  if (v.isPending) return <Loading />;
  if (v.isError) {
    return <div className="space-y-4">{back}<div className="card p-8 text-center">{t('This vacancy is not open for applications. It may have closed.')}</div></div>;
  }
  const d = v.data;
  if (receipt) {
    return (
      <div className="card mx-auto max-w-xl space-y-3 p-8 text-center" role="status">
        <CheckCircle2 className="mx-auto size-12 text-green-ink" />
        <h1 className="text-xl font-bold">{t('Your application has been received')}</h1>
        <p>{receipt.title} ({receipt.advertNo})</p>
        <p className="text-ink-2">{t('Your reference number')}</p>
        <p className="text-2xl font-bold tracking-wider text-navy-deep">{receipt.applicationNo}</p>
        <p className="text-ink-2">{t('Keep this number. Quote it if you contact CIABOC about your application.')}</p>
        <div className="pt-2">{back}</div>
      </div>
    );
  }
  return (
    <div className="space-y-5">
      {back}
      <div className="grid items-start gap-5 lg:grid-cols-[1fr_420px]">
        <article className="card space-y-5 p-6">
          <div>
            <p className="text-[12.5px] font-semibold tracking-wide text-gold-ink">{d.advertNo}</p>
            <h1 className="text-2xl font-bold tracking-tight">{d.title}</h1>
            <p className="text-ink-2">{designation(d)}{d.grade ? `, ${d.grade}` : ''}</p>
            <div className="mt-2 flex flex-wrap gap-x-4 gap-y-1 text-[13.5px]">
              <span className="inline-flex items-center gap-1.5 text-ink-2"><Users className="size-4" /> {d.posts} {t(d.posts === 1 ? 'post' : 'posts')}</span>
              <Closing date={d.closingDate} />
            </div>
          </div>
          <div className="gold-rule" />
          <Section title={t('Duties')}>{d.description}</Section>
          <Section title={t('Qualifications and experience required')}>{d.requirements}</Section>
          {d.selectionMethod && <Section title={t('Method of selection')}>{d.selectionMethod}</Section>}
          {d.salaryScale && <Section title={t('Salary scale')}>{d.salaryScale}</Section>}
        </article>
        <ApplyForm v={d} onDone={setReceipt} />
      </div>
    </div>
  );
}

const MAX_CV = 5 * 1024 * 1024;

function ApplyForm({ v, onDone }: { v: PublicVacancy; onDone: (r: ApplicationReceipt) => void }) {
  const { t } = useI18n();
  const [f, setF] = useState({ fullName: '', nic: '', dateOfBirth: '', gender: '', email: '', phone: '', address: '', qualifications: '', experience: '', website: '' });
  const [cv, setCv] = useState<File | null>(null);
  const [consent, setConsent] = useState(false);
  const [errors, setErrors] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const set = (k: keyof typeof f) => (e: { target: { value: string } }) => setF({ ...f, [k]: e.target.value });

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const problems: string[] = [];
    if (!cv) problems.push(t('Attach your CV as a PDF file.'));
    else if (cv.size > MAX_CV) problems.push(t('The CV is larger than 5 MB. Make the file smaller and try again.'));
    else if (!cv.name.toLowerCase().endsWith('.pdf')) problems.push(t('The CV must be a PDF file.'));
    if (!consent) problems.push(t('Tick the box to agree that CIABOC may keep and use your details for this recruitment.'));
    setErrors(problems);
    if (problems.length) return;
    const data = new FormData();
    Object.entries(f).forEach(([k, val]) => data.append(k, val));
    data.append('consent', 'true');
    data.append('cv', cv!);
    setBusy(true);
    try {
      onDone(await api.post<ApplicationReceipt>(`/public/vacancies/${v.advertNo}/applications`, data));
      window.scrollTo({ top: 0 });
    } catch (err) {
      setErrors(err instanceof ApiError ? err.messages : [String(err)]);
    } finally {
      setBusy(false);
    }
  };

  return (
    <form onSubmit={submit} className="card space-y-4 p-5 lg:sticky lg:top-4" aria-labelledby="apply-heading">
      <div>
        <h2 id="apply-heading" className="text-lg font-bold">{t('Apply for this vacancy')}</h2>
        <p className="text-[13px] text-ink-2">{t('All fields are required unless marked optional.')}</p>
      </div>
      <TextField label={t('Full name')} required maxLength={250} autoComplete="name" value={f.fullName} onChange={set('fullName')} />
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label={t('NIC number')} required maxLength={12} hint="200012345678 / 951234567V" value={f.nic} onChange={set('nic')} />
        <TextField label={t('Date of birth')} type="date" required autoComplete="bday" max={today()} value={f.dateOfBirth} onChange={set('dateOfBirth')} />
      </div>
      <SelectField label={`${t('Gender')} (${t('optional')})`} value={f.gender} onChange={set('gender')}>
        <option value="">—</option><option value="MALE">{t('Male')}</option><option value="FEMALE">{t('Female')}</option><option value="OTHER">{t('Other')}</option>
      </SelectField>
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField label={t('Email')} type="email" required maxLength={200} autoComplete="email" value={f.email} onChange={set('email')} />
        <TextField label={t('Telephone')} type="tel" required maxLength={20} autoComplete="tel" placeholder="0771234567" value={f.phone} onChange={set('phone')} />
      </div>
      <AreaField label={t('Postal address')} required rows={2} maxLength={1000} autoComplete="street-address" value={f.address} onChange={set('address')} />
      <AreaField label={t('Qualifications')} required rows={3} maxLength={10000} hint={t('Educational and professional qualifications, with years')} value={f.qualifications} onChange={set('qualifications')} />
      <AreaField label={`${t('Work experience')} (${t('optional')})`} rows={3} maxLength={10000} value={f.experience} onChange={set('experience')} />
      {/* Hidden from people; automated form-fillers tend to fill it in. */}
      <div aria-hidden className="absolute -left-[9999px] h-0 overflow-hidden">
        <label>Website <input tabIndex={-1} autoComplete="off" value={f.website} onChange={set('website')} /></label>
      </div>
      <label className="block">
        <span className="mb-1 block font-semibold">{t('CV')} <span className="font-normal text-ink-2">(PDF, {t('up to')} 5 MB)</span></span>
        <span className="flex items-center gap-3 rounded-lg border border-dashed border-line bg-canvas p-3">
          <FileText className="size-5 shrink-0 text-ink-2" />
          <input type="file" required accept="application/pdf,.pdf" className="min-w-0 flex-1 text-[13px]" onChange={(e) => setCv(e.target.files?.[0] ?? null)} />
        </span>
      </label>
      <label className="flex items-start gap-2.5 text-[13.5px]">
        <input type="checkbox" className="mt-1 size-4" checked={consent} onChange={(e) => setConsent(e.target.checked)} />
        <span>{t('I confirm that the information I have given is true, and I agree that CIABOC may keep and use my details and CV for this recruitment.')}</span>
      </label>
      <Issues list={errors} />
      <Button type="submit" look="primary" disabled={busy} className="w-full py-2.5">{busy ? t('Sending…') : t('Submit application')}</Button>
    </form>
  );
}
