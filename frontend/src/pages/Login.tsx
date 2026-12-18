import { useState } from 'react';
import { api, ApiError, type Me } from '../api';
import { useI18n, type Lang } from '../i18n';
import { Button, Issues, TextField } from '../ui';

export function Login({ onDone }: { onDone: (me: Me) => void }) {
  const { t, lang, setLang } = useI18n();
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
    <main className="grid min-h-dvh place-items-center p-4">
      <form onSubmit={(e) => { e.preventDefault(); void submit(); }} className="card w-full max-w-sm space-y-4 p-6">
        <div>
          <h1 className="text-2xl font-extrabold tracking-tight">CIABOC <span className="text-teal-bar">HRMS</span></h1>
          <p className="text-ink-2">Organization, establishment and cadre</p>
        </div>
        <Issues list={errors} />
        <TextField label={t('Username')} autoComplete="username" autoFocus required value={username} onChange={(e) => setUsername(e.target.value)} />
        <TextField label={t('Password')} type="password" autoComplete="current-password" required value={password} onChange={(e) => setPassword(e.target.value)} />
        <Button type="submit" look="primary" disabled={busy} className="w-full py-2">{t('Sign in')}</Button>
        <div className="flex justify-center gap-4">
          {([['en', 'English'], ['si', 'සිංහල'], ['ta', 'தமிழ்']] as [Lang, string][]).map(([k, label]) => (
            <button key={k} type="button" lang={k} aria-pressed={lang === k} onClick={() => setLang(k)} className={lang === k ? 'font-bold' : 'text-ink-2 hover:underline'}>{label}</button>
          ))}
        </div>
      </form>
    </main>
  );
}
