import { LogIn } from 'lucide-react';
import { useEffect, useState } from 'react';
import { LanguageSwitch } from '../components/LanguageSwitch';
import { useI18n } from '../i18n';
import { Button, Loading } from '../ui';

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

/** Starts the sign-in through the CIABOC SSO; the server sends the browser there. */
const START = '/api/oauth2/authorization/sso';
const RETURN_TO = 'hrms.return-to';
const STARTED = 'hrms.signin-started';

/** Sends the browser to the SSO, remembering the page to come back to. */
export function goToSso() {
  const here = window.location.pathname + window.location.search;
  if (here !== '/' && !here.includes('signin=')) sessionStorage.setItem(RETURN_TO, here);
  sessionStorage.setItem(STARTED, String(Date.now()));
  window.location.assign(START);
}

/** After a sign-in: forgets the attempt and returns the page the person was on, if any. */
export function returnAfterSignIn(): string | null {
  sessionStorage.removeItem(STARTED);
  const to = sessionStorage.getItem(RETURN_TO);
  sessionStorage.removeItem(RETURN_TO);
  return to;
}

type Why = 'go' | 'refused' | 'denied' | 'failed' | 'looped' | 'expired';

/** What to show, decided once: the address is cleaned up after reading it. */
function why(expired: boolean): { why: Why; code: string | null } {
  const params = new URLSearchParams(window.location.search);
  const outcome = params.get('signin');
  const code = params.get('error');
  if (outcome === 'refused') return { why: 'refused', code: null };
  if (outcome) return { why: code === 'access_denied' ? 'denied' : 'failed', code };
  if (expired) return { why: 'expired', code: null };
  // Back again within seconds of starting a sign-in that the SSO accepted: the session cookie did not stick.
  const started = Number(sessionStorage.getItem(STARTED) ?? 0);
  if (Date.now() - started < 20_000) return { why: 'looped', code: null };
  return { why: 'go', code: null };
}

const messages: Record<Exclude<Why, 'go'>, string> = {
  refused: 'Your SSO account could not be matched to the HRMS records: its username belongs to another person here. Ask the HRMS administrator.',
  denied: 'The CIABOC SSO did not let you open the HRMS. Ask the SSO administrator to give you a role in the HRMS.',
  failed: 'Signing in through the CIABOC SSO did not complete. Try again; if it keeps failing, tell the system administrator.',
  looped: 'Signing in did not complete: the browser did not keep the HRMS session. Open the HRMS at its https address and allow cookies for it.',
  expired: 'Your session has ended. Sign in again to continue.',
};

/** Shown without a session. Normally it goes straight on to the SSO; it stays only to explain a sign-in that did not work. */
export function SignIn({ expired = false }: { expired?: boolean }) {
  const { t } = useI18n();
  const [state] = useState(() => why(expired));
  useEffect(() => {
    if (state.why === 'go') goToSso();
    else if (state.why !== 'expired' && state.why !== 'looped') {
      sessionStorage.removeItem(STARTED);
      window.history.replaceState(null, '', '/');
    }
  }, [state]);
  if (state.why === 'go') return <Loading />;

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
      {/* Right: what happened, and the way to sign in */}
      <main className="flex flex-col items-center justify-center p-4 py-8 md:p-10">
        <div className="w-full max-w-[460px] space-y-5 rounded-2xl bg-white p-7 shadow-[0_10px_40px_rgb(15_31_69/0.10)] sm:p-9">
          <div className="flex justify-end"><LanguageSwitch /></div>
          <div>
            <p className="text-[12.5px] font-medium text-ink-2">CIABOC HRMS</p>
            <h2 className="mt-0.5 text-[22px] font-bold text-navy-night">{t('Sign in')}</h2>
            <p className="mt-1 text-ink-2">{t('Sign in with your CIABOC SSO account, the same one as for the other CIABOC systems.')}</p>
          </div>
          <p role={state.why === 'expired' ? 'status' : 'alert'}
            className={`rounded-lg px-3 py-2.5 ${state.why === 'expired' ? 'bg-navy-tint text-navy-deep' : 'bg-red-tint text-red-ink'}`}>
            {t(messages[state.why])}
            {state.code && state.why === 'failed' && <span className="mt-1 block text-[12px] opacity-75">{state.code}</span>}
          </p>
          <Button look="primary" onClick={goToSso} className="w-full rounded-lg py-3 text-[15px]">
            <LogIn className="size-4" /> {t('Sign in with CIABOC SSO')}
          </Button>
          <p className="border-t border-rule pt-4 text-center text-[13px] text-ink-2">
            {t('Trouble signing in?')} <b className="text-navy-night">{t('Contact the system administrator.')}</b>
          </p>
        </div>
        <p className="mt-6 text-[12.5px] text-ink-2 md:hidden">{t('For authorized CIABOC staff only. Every action is recorded.')}</p>
        <p className="mt-2 text-[12.5px] text-ink-2">© CIABOC · HRMS</p>
      </main>
    </div>
  );
}
