import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ClipboardCheck, History, KeyRound, LayoutDashboard, ListTree, LogOut, Menu, Network, Scale, SlidersHorizontal, UserCog, Users, type LucideIcon,
} from 'lucide-react';
import { lazy, Suspense, useEffect, useState } from 'react';
import { Navigate, NavLink, Route, Routes, useLocation } from 'react-router-dom';
import { api, ApiError, type ChangeSetSummary, type CadreRequest, type Me, type Permission } from './api';
import { useI18n, type Lang } from './i18n';
import { MeContext, useCan, useMe, useSave } from './lib';
import { Login } from './pages/Login';
import { FormDialog, Loading, TextField } from './ui';

const Overview = lazy(() => import('./pages/Overview'));
const OrgChart = lazy(() => import('./pages/org/OrgChartPage'));
const Posts = lazy(() => import('./pages/Posts'));
const Cadre = lazy(() => import('./pages/Cadre'));
const CadreRequestPage = lazy(() => import('./pages/CadreRequestPage'));
const Approvals = lazy(() => import('./pages/Approvals'));
const Employees = lazy(() => import('./pages/Employees'));
const Reference = lazy(() => import('./pages/Reference'));
const UsersPage = lazy(() => import('./pages/Users'));
const Audit = lazy(() => import('./pages/Audit'));

export function App() {
  const client = useQueryClient();
  const me = useQuery({
    queryKey: ['me'],
    queryFn: () => api.get<Me>('/auth/me').catch((e) => {
      if (e instanceof ApiError && e.status === 401) return null;
      throw e;
    }),
    staleTime: Infinity,
  });
  useEffect(() => {
    const out = () => { client.clear(); client.setQueryData(['me'], null); };
    window.addEventListener('hrms:signed-out', out);
    return () => window.removeEventListener('hrms:signed-out', out);
  }, [client]);

  if (me.isPending) return <Loading />;
  if (me.isError) return <p role="alert" className="p-8 text-center text-red-ink">{me.error.message}</p>;
  if (!me.data) return <Login onDone={(m) => client.setQueryData(['me'], m)} />;
  return <MeContext.Provider value={me.data}><Shell /></MeContext.Provider>;
}

const nav: { to: string; label: string; icon: LucideIcon; need: Permission }[] = [
  { to: '/', label: 'Overview', icon: LayoutDashboard, need: 'ORG_VIEW' },
  { to: '/org', label: 'Organization chart', icon: Network, need: 'ORG_VIEW' },
  { to: '/posts', label: 'Establishment posts', icon: ListTree, need: 'ORG_VIEW' },
  { to: '/cadre', label: 'Cadre', icon: Scale, need: 'ORG_VIEW' },
  { to: '/approvals', label: 'Approvals', icon: ClipboardCheck, need: 'ORG_VIEW' },
  { to: '/employees', label: 'Employees', icon: Users, need: 'ORG_VIEW' },
  { to: '/reference', label: 'Reference data', icon: SlidersHorizontal, need: 'ORG_VIEW' },
  { to: '/users', label: 'Users', icon: UserCog, need: 'USER_ADMIN' },
  { to: '/audit', label: 'Audit trail', icon: History, need: 'AUDIT_VIEW' },
];

/** Requests this user can decide on: submitted, and prepared by someone else. */
export function useWaiting() {
  const can = useCan();
  const me = useMe();
  const sets = useQuery({ queryKey: ['change-sets'], queryFn: () => api.get<ChangeSetSummary[]>('/org/change-sets') });
  const requests = useQuery({ queryKey: ['cadre-requests'], queryFn: () => api.get<CadreRequest[]>('/cadre/requests') });
  const mine = (r: { status: string; submittedBy: string | null; createdBy: string }) =>
    r.status === 'SUBMITTED' && r.submittedBy !== me.username && r.createdBy !== me.username;
  return {
    sets: sets.data ?? [], requests: requests.data ?? [], pending: sets.isPending || requests.isPending,
    count: (can('ORG_APPROVE') ? (sets.data ?? []).filter(mine).length : 0) + (can('CADRE_APPROVE') ? (requests.data ?? []).filter(mine).length : 0),
  };
}

function Shell() {
  const { t, lang, setLang } = useI18n();
  const can = useCan();
  const me = useMe();
  const client = useQueryClient();
  const waiting = useWaiting();
  const location = useLocation();
  const [open, setOpen] = useState(false);
  const [password, setPassword] = useState(false);
  useEffect(() => setOpen(false), [location.pathname]);
  const signOut = useSave(() => api.post('/auth/logout'), null, () => { client.clear(); client.setQueryData(['me'], null); });

  return (
    <div className="flex min-h-dvh">
      <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-[80] focus:rounded-lg focus:bg-white focus:px-3 focus:py-2">Skip to content</a>
      {open && <div className="fixed inset-0 z-30 bg-ink/30 lg:hidden" onClick={() => setOpen(false)} />}
      <aside className={`fixed inset-y-0 left-0 z-40 flex w-56 shrink-0 flex-col border-r border-rule bg-white transition-transform lg:sticky lg:top-0 lg:h-dvh lg:translate-x-0 ${open ? '' : '-translate-x-full'}`}>
        <div className="px-4 pt-4 pb-3">
          <p className="text-lg leading-tight font-extrabold tracking-tight">CIABOC <span className="text-teal-bar">HRMS</span></p>
        </div>
        <nav aria-label="Main" className="flex-1 space-y-0.5 overflow-y-auto px-2">
          {nav.filter((n) => can(n.need)).map(({ to, label, icon: Icon }) => (
            <NavLink key={to} to={to} end={to === '/'}
              className={({ isActive }) => `flex items-center gap-2.5 rounded-lg px-2.5 py-2 font-semibold ${isActive ? 'bg-violet-tint text-violet-deep' : 'text-ink-2 hover:bg-canvas hover:text-ink'}`}>
              <Icon className="size-4.5 shrink-0" /> <span className="flex-1">{t(label)}</span>
              {to === '/approvals' && waiting.count > 0 && <span className="rounded-full bg-violet-deep px-1.5 text-[12px] text-white">{waiting.count}</span>}
            </NavLink>
          ))}
        </nav>
        <div className="space-y-2 border-t border-rule p-3">
          <label className="flex items-center gap-2 text-ink-2">{t('Language')}
            <select value={lang} onChange={(e) => setLang(e.target.value as Lang)} className="input !w-auto flex-1 !px-2 !py-1">
              <option value="en">English</option><option value="si">සිංහල</option><option value="ta">தமிழ்</option>
            </select>
          </label>
          <p className="font-semibold">{me.displayName}</p>
          <button onClick={() => setPassword(true)} className="flex items-center gap-2 text-left text-ink-2 hover:text-ink"><KeyRound className="size-4" /> {t('Change password')}</button>
          <button onClick={() => signOut.mutate(undefined)} className="flex items-center gap-2 text-ink-2 hover:text-ink"><LogOut className="size-4" /> {t('Sign out')}</button>
        </div>
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        <div className="flex items-center gap-3 border-b border-rule bg-white px-4 py-2 lg:hidden">
          <button onClick={() => setOpen(true)} aria-label="Open menu" className="rounded-lg p-1.5 hover:bg-canvas"><Menu className="size-5" /></button>
          <p className="font-extrabold">CIABOC HRMS</p>
        </div>
        <main id="main" className="min-w-0 flex-1">
          <Suspense fallback={<Loading />}>
            <Routes>
              {can('ORG_VIEW') && <>
                <Route path="/" element={<Overview />} />
                <Route path="/org" element={<OrgChart />} />
                <Route path="/posts" element={<Posts />} />
                <Route path="/cadre" element={<Cadre />} />
                <Route path="/cadre/requests/:id" element={<CadreRequestPage />} />
                <Route path="/approvals" element={<Approvals />} />
                <Route path="/employees" element={<Employees />} />
                <Route path="/reference" element={<Reference />} />
              </>}
              {can('USER_ADMIN') && <Route path="/users" element={<UsersPage />} />}
              {can('AUDIT_VIEW') && <Route path="/audit" element={<Audit />} />}
              <Route path="*" element={<Navigate to="/" replace />} />
            </Routes>
          </Suspense>
        </main>
      </div>
      {password && <PasswordDialog onClose={() => setPassword(false)} />}
    </div>
  );
}

function PasswordDialog({ onClose }: { onClose: () => void }) {
  const { t } = useI18n();
  const [f, setF] = useState({ currentPassword: '', newPassword: '' });
  const save = useSave(() => api.post('/auth/password', f), 'Password changed.', onClose);
  return (
    <FormDialog title={t('Change password')} onClose={onClose} onSubmit={() => save.mutate(undefined)} busy={save.isPending}>
      <TextField label="Current password" type="password" autoComplete="current-password" required value={f.currentPassword} onChange={(e) => setF({ ...f, currentPassword: e.target.value })} />
      <TextField label="New password" type="password" autoComplete="new-password" required minLength={10} hint="At least 10 characters" value={f.newPassword} onChange={(e) => setF({ ...f, newPassword: e.target.value })} />
    </FormDialog>
  );
}
