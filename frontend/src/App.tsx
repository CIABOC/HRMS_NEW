import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import {
  Award, ClipboardCheck, FileCog, FolderOpen, History, KeyRound, LayoutDashboard, ListTree, LogOut, Menu, Network, Scale, Settings2, SlidersHorizontal, Target,
  UserCog, Users, type LucideIcon,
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
const People = lazy(() => import('./pages/people/People'));
const PersonPage = lazy(() => import('./pages/people/PersonPage'));
const NewPerson = lazy(() => import('./pages/people/PersonPage').then((m) => ({ default: m.NewPerson })));
const FormSetup = lazy(() => import('./pages/people/FormSetup'));
const Appraisals = lazy(() => import('./pages/performance/Appraisals'));
const AppraisalPage = lazy(() => import('./pages/performance/AppraisalPage'));
const PerformanceSetup = lazy(() => import('./pages/performance/Setup'));
const Careers = lazy(() => import('./pages/performance/Careers'));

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
    const out = () => signedOut(client);
    window.addEventListener('hrms:signed-out', out);
    return () => window.removeEventListener('hrms:signed-out', out);
  }, [client]);

  if (me.isPending) return <Loading />;
  if (me.isError) return <p role="alert" className="p-8 text-center text-red-ink">{me.error.message}</p>;
  if (!me.data) return <Login onDone={(m) => client.setQueryData(['me'], m)} />;
  return <MeContext.Provider value={me.data}><Shell /></MeContext.Provider>;
}

/**
 * Shows the sign-in page and forgets the previous user's data. The 'me' query is updated in place, never
 * removed: removing it would leave App watching a destroyed query, and the page would not change.
 */
function signedOut(client: QueryClient) {
  void client.cancelQueries();
  client.setQueryData(['me'], null);
  client.removeQueries({ predicate: (q) => q.queryKey[0] !== 'me' });
}

/** need: one of these permissions; an empty list means every signed-in user. */
const nav: { to: string; label: string; icon: LucideIcon; need: Permission[] }[] = [
  { to: '/', label: 'Overview', icon: LayoutDashboard, need: ['ORG_VIEW'] },
  { to: '/org', label: 'Organization chart', icon: Network, need: ['ORG_VIEW'] },
  { to: '/posts', label: 'Establishment posts', icon: ListTree, need: ['ORG_VIEW'] },
  { to: '/cadre', label: 'Cadre', icon: Scale, need: ['ORG_VIEW'] },
  { to: '/approvals', label: 'Approvals', icon: ClipboardCheck, need: ['ORG_VIEW'] },
  { to: '/people', label: 'Personal files', icon: FolderOpen, need: ['PERSON_VIEW'] },
  { to: '/employees', label: 'Employees', icon: Users, need: ['ORG_VIEW'] },
  { to: '/performance', label: 'Appraisals', icon: Target, need: [] },
  { to: '/performance/careers', label: 'Increments and promotions', icon: Award, need: ['PERFORMANCE_MANAGE', 'PERFORMANCE_DECIDE'] },
  { to: '/performance/setup', label: 'Performance setup', icon: Settings2, need: ['PERFORMANCE_CONFIGURE', 'PERFORMANCE_MANAGE'] },
  { to: '/reference', label: 'Reference data', icon: SlidersHorizontal, need: ['ORG_VIEW'] },
  { to: '/person-form', label: 'Personal file setup', icon: FileCog, need: ['PERSON_FORM_ADMIN'] },
  { to: '/users', label: 'Users', icon: UserCog, need: ['USER_ADMIN'] },
  { to: '/audit', label: 'Audit trail', icon: History, need: ['AUDIT_VIEW'] },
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
  // Not useSave: that refetches every query, which would only race the sign-out with 401s.
  const signOut = useMutation({
    mutationFn: () => api.post('/auth/logout'),
    onSettled: () => signedOut(client),
  });

  return (
    <div className="flex min-h-dvh">
      <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-[80] focus:rounded-lg focus:bg-white focus:px-3 focus:py-2">Skip to content</a>
      {open && <div className="fixed inset-0 z-30 bg-ink/30 lg:hidden" onClick={() => setOpen(false)} />}
      <aside className={`fixed inset-y-0 left-0 z-40 flex w-56 shrink-0 flex-col bg-navy-deep text-white shadow-xl transition-transform lg:sticky lg:top-0 lg:h-dvh lg:translate-x-0 ${open ? '' : '-translate-x-full'}`}>
        <div className="px-4 pt-5 pb-4">
          <div className="mx-auto w-fit rounded-xl bg-white px-3 py-2 shadow-md ring-2 ring-gold-bright/70">
            <img src="/ciaboc-logo.png" alt="CIABOC" className="h-20 w-auto" />
          </div>
          <p className="mt-3 text-center text-lg leading-tight font-extrabold tracking-[0.2em] text-gold-bright">HRMS</p>
          <p className="mt-0.5 text-center text-[11.5px] tracking-wide text-white/55 uppercase">Establishment &amp; cadre</p>
          <div className="gold-rule mt-3" />
        </div>
        <nav aria-label="Main" className="flex-1 space-y-0.5 overflow-y-auto px-2">
          {nav.filter((n) => n.need.length === 0 || n.need.some(can)).map(({ to, label, icon: Icon }) => (
            <NavLink key={to} to={to} end={to === '/' || to === '/performance'}
              className={({ isActive }) => `flex items-center gap-2.5 rounded-lg px-2.5 py-2 font-semibold ${isActive ? 'bg-white/10 text-gold-bright shadow-[inset_3px_0_0_var(--color-gold-bright)]' : 'text-white/75 hover:bg-white/5 hover:text-white'}`}>
              <Icon className="size-4.5 shrink-0" /> <span className="flex-1">{t(label)}</span>
              {to === '/approvals' && waiting.count > 0 && <span className="rounded-full bg-gold-bright px-1.5 text-[12px] font-bold text-navy-deep">{waiting.count}</span>}
            </NavLink>
          ))}
        </nav>
        <div className="space-y-2 border-t border-white/10 p-3">
          <label className="flex items-center gap-2 text-white/70">{t('Language')}
            <select value={lang} onChange={(e) => setLang(e.target.value as Lang)} className="input !w-auto flex-1 !px-2 !py-1">
              <option value="en">English</option><option value="si">සිංහල</option><option value="ta">தமிழ்</option>
            </select>
          </label>
          <p className="font-semibold text-gold-pill">{me.displayName}</p>
          <button onClick={() => setPassword(true)} className="flex items-center gap-2 text-left text-white/70 hover:text-white"><KeyRound className="size-4" /> {t('Change password')}</button>
          <button onClick={() => signOut.mutate(undefined)} className="flex items-center gap-2 text-white/70 hover:text-white"><LogOut className="size-4" /> {t('Sign out')}</button>
        </div>
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        <div className="flex items-center gap-3 border-b-2 border-gold-bar bg-navy-deep px-4 py-2 text-white lg:hidden">
          <button onClick={() => setOpen(true)} aria-label="Open menu" className="rounded-lg p-1.5 hover:bg-white/10"><Menu className="size-5" /></button>
          <img src="/ciaboc-logo.png" alt="" className="h-8 w-auto rounded bg-white p-0.5" /><p className="font-extrabold tracking-wide">CIABOC <span className="text-gold-bright">HRMS</span></p>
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
              {can('PERSON_VIEW') && <>
                <Route path="/people" element={<People />} />
                <Route path="/people/:id" element={<PersonPage />} />
              </>}
              {can('PERSON_EDIT') && <Route path="/people/new" element={<NewPerson />} />}
              {can('PERSON_FORM_ADMIN') && <Route path="/person-form" element={<FormSetup />} />}
              {can('USER_ADMIN') && <Route path="/users" element={<UsersPage />} />}
              {can('AUDIT_VIEW') && <Route path="/audit" element={<Audit />} />}
              <Route path="/performance" element={<Appraisals />} />
              <Route path="/performance/:id" element={<AppraisalPage />} />
              {(can('PERFORMANCE_MANAGE') || can('PERFORMANCE_DECIDE')) && <Route path="/performance/careers" element={<Careers />} />}
              {(can('PERFORMANCE_CONFIGURE') || can('PERFORMANCE_MANAGE')) && <Route path="/performance/setup" element={<PerformanceSetup />} />}
              <Route path="*" element={<Navigate to={can('ORG_VIEW') ? '/' : '/performance'} replace />} />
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
