import { useState } from 'react';
import { api, ApiError, type Me } from '../api';
import { LanguageSwitch } from '../components/LanguageSwitch';
import { useI18n } from '../i18n';
import { Button, Issues, TextField } from '../ui';

/** The Commission's name as the CIABOC website shows it, in all three languages. */
export function CommissionName({ className = '' }: { className?: string }) {
  return (
    <div className={`leading-snug ${className}`}>
      <p lang="si" className="text-[13px] font-semibold">අල්ලස් හෝ දූෂණ චෝදනා විමර්ශන කොමිෂන් සභාව</p>
      <p lang="ta" className="text-[12px] font-semibold">இலஞ்சம் அல்லது ஊழல் பற்றிய சார்த்துதல்களைப் புலனாய்வு செய்வதற்கான ஆணைக்குழு</p>
      <p lang="en" className="text-[11.5px] font-bold tracking-[0.02em] uppercase">Commission to Investigate Allegations of Bribery or Corruption</p>
    </div>
  );
}

export function Login({ onDone }: { onDone: (me: Me) => void }) {
  const { t } = useI18n();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);

  async function submit() {
    setBusy(true);
    setErrors([]);
    try {
      onDone(await api.post<Me>('/auth/login', { username, password }));
    } catch (e) {
      setErrors(e instanceof ApiError ? e.messages : ['Something went wrong. Try again.']);
      setBusy(false);
    }
  }

  return (
    <div className="grid min-h-dvh bg-[#f3f1ec] md:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
      {/* Left: the Commission's panel. Lines and rings are decoration only. */}
      <section className="login-panel on-dark relative flex flex-col justify-end overflow-hidden px-6 pt-6 pb-8 text-white md:px-12 md:pb-16 lg:px-16">
        <div className="pointer-events-none absolute -top-40 right-[-6rem] size-[420px] rounded-full border border-white/35" aria-hidden />
        <div className="pointer-events-none absolute -bottom-56 left-1/2 hidden size-[560px] rounded-full border border-white/35 md:block" aria-hidden />
        <div className="relative max-w-md">
          <div className="flex items-center gap-3">
            <span className="grid size-14 shrink-0 place-items-center rounded-full bg-white ring-2 ring-gold shadow-[0_6px_18px_rgb(0_0_0/0.3)]">
              <img src="/ciaboc-logo.png" alt="CIABOC" className="h-10 w-auto" />
            </span>
            <CommissionName className="min-w-0 text-white/90" />
          </div>
          <span className="mt-6 block h-[3px] w-12 rounded-full bg-gold md:mt-8" aria-hidden />
          <h1 className="mt-4 text-[26px] leading-tight font-extrabold text-white md:text-[34px]">
            {t('Human Resource')} <span className="text-gold">{t('Management System')}</span>
          </h1>
          <p className="mt-3 hidden max-w-sm text-white/70 md:block">{t('Establishment, cadre, personal files, approvals, performance and recruitment, in one place.')}</p>
          <p className="mt-8 hidden text-[12.5px] text-white/50 md:block">{t('For authorized CIABOC staff only. Every action is recorded.')}</p>
        </div>
      </section>
      {/* Right: the sign-in card */}
      <main className="flex flex-col items-center justify-center p-4 py-8 md:p-10">
        <form onSubmit={(e) => { e.preventDefault(); void submit(); }}
          className="w-full max-w-[460px] space-y-5 rounded-2xl bg-white p-7 shadow-[0_10px_40px_rgb(15_31_69/0.10)] sm:p-9">
          <div className="flex justify-end"><LanguageSwitch /></div>
          <div>
            <p className="text-[12.5px] font-medium text-ink-2">CIABOC HRMS</p>
            <h2 className="mt-0.5 text-[22px] font-bold text-navy-night">{t('Sign in')}</h2>
            <p className="mt-1 text-ink-2">{t('Use the account given to you by the system administrator.')}</p>
          </div>
          <Issues list={errors} />
          <TextField label={t('Username')} autoComplete="username" autoFocus required value={username} onChange={(e) => setUsername(e.target.value)} />
          <TextField label={t('Password')} type="password" autoComplete="current-password" required value={password} onChange={(e) => setPassword(e.target.value)} />
          <Button type="submit" look="primary" disabled={busy} className="w-full rounded-lg py-3 text-[15px]">{busy ? t('Signing in…') : t('Sign in')}</Button>
          <p className="border-t border-rule pt-4 text-center text-[13px] text-ink-2">
            {t('Trouble signing in?')} <b className="text-navy-night">{t('Contact the system administrator.')}</b>
          </p>
        </form>
        <p className="mt-6 text-[12.5px] text-ink-2 md:hidden">{t('For authorized CIABOC staff only. Every action is recorded.')}</p>
        <p className="mt-2 text-[12.5px] text-ink-2">© CIABOC · HRMS</p>
      </main>
    </div>
  );
}
