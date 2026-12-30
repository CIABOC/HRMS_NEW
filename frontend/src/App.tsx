import { useMutation, useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import {
  Award, Bell, BriefcaseBusiness, ChevronDown, ChevronRight, ClipboardCheck, FileCog, GitBranch, UserRoundCheck, FolderOpen, History, KeyRound, LayoutDashboard, ListTree, LogOut, Menu, Network, PanelLeftClose, PanelLeftOpen, Scale, Settings2, SlidersHorizontal, Target,
  UserCog, Users, X, type LucideIcon,
  BellRing, ScrollText,
} from 'lucide-react';
import { lazy, Suspense, useCallback, useEffect, useRef, useState } from 'react';
import { Navigate, NavLink, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { api, ApiError, type ChangeSetSummary, type CadreRequest, type InboxItem, type Me, type NotificationInbox, type Permission } from './api';
import { LanguageSwitch } from './components/LanguageSwitch';
import { useI18n } from './i18n';
import { MeContext, useCan, useMe, useSave } from './lib';
import { Login } from './pages/Login';
import { FormDialog, Loading, TextField } from './ui';

const Overview = lazy(() => import('./pages/Overview'));
const OrgChart = lazy(() => import('./pages/org/OrgChartPage'));
const Posts = lazy(() => import('./pages/Posts'));
const Cadre = lazy(() => import('./pages/Cadre'));
const CadreRequestPage = lazy(() => import('./pages/CadreRequestPage'));
const Approvals = lazy(() => import('./pages/Approvals'));
const WorkflowSetup = lazy(() => import('./pages/WorkflowSetup'));
const Delegations = lazy(() => import('./pages/Delegations'));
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
const Recruitment = lazy(() => import('./pages/recruitment/Recruitment'));
const AdvertPage = lazy(() => import('./pages/recruitment/AdvertPage'));
const Vacancies = lazy(() => import('./pages/recruitment/Vacancies'));
const VacancyPage = lazy(() => import('./pages/recruitment/VacancyPage'));
const Schemes = lazy(() => import('./pages/recruitment/Schemes'));
const SchemePage = lazy(() => import('./pages/recruitment/Schemes').then((m) => ({ default: m.SchemePage })));
const CareersPortal = lazy(() => import('./pages/careers/Careers'));

export function App() {
  const client = useQueryClient();
  // The careers page is public: it needs no sign-in and never shows the staff system.
  const isPublic = useLocation().pathname.startsWith('/careers');
  const me = useQuery({
    enabled: !isPublic,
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

  if (isPublic) return <Suspense fallback={<Loading />}><CareersPortal /></Suspense>;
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

type NavItem = { to: string; label: string; icon: LucideIcon; need: Permission[] };

/** The menu, in sections. need: one of these permissions; an empty list means every signed-in user. */
const nav: { label: string | null; items: NavItem[] }[] = [
  { label: null, items: [
    { to: '/', label: 'Overview', icon: LayoutDashboard, need: ['ORG_VIEW'] },
  ] },
  { label: 'My work', items: [
    { to: '/approvals', label: 'Approvals', icon: ClipboardCheck, need: [] },
    { to: '/delegations', label: 'Delegations', icon: UserRoundCheck, need: [] },
  ] },
  { label: 'Organization', items: [
    { to: '/org', label: 'Organization chart', icon: Network, need: ['ORG_VIEW'] },
    { to: '/posts', label: 'Establishment posts', icon: ListTree, need: ['ORG_VIEW'] },
    { to: '/cadre', label: 'Cadre', icon: Scale, need: ['ORG_VIEW'] },
  ] },
  { label: 'People', items: [
    { to: '/employees', label: 'Employees', icon: Users, need: ['ORG_VIEW'] },
    { to: '/people', label: 'Personal files', icon: FolderOpen, need: ['PERSON_VIEW'] },
    { to: '/vacancies', label: 'Vacancies', icon: BellRing, need: ['RECRUITMENT_MANAGE', 'RECRUITMENT_APPROVE', 'VACANCY_CONFIGURE', 'AUDIT_VIEW'] },
    { to: '/recruitment', label: 'Recruitment', icon: BriefcaseBusiness, need: ['RECRUITMENT_MANAGE', 'RECRUITMENT_APPROVE', 'AUDIT_VIEW'] },
    { to: '/recruitment/schemes', label: 'Schemes of recruitment', icon: ScrollText, need: ['RECRUITMENT_MANAGE', 'RECRUITMENT_APPROVE', 'AUDIT_VIEW'] },
  ] },
  { label: 'Performance', items: [
    { to: '/performance', label: 'Appraisals', icon: Target, need: [] },
    { to: '/performance/careers', label: 'Increments and promotions', icon: Award, need: ['PERFORMANCE_MANAGE', 'PERFORMANCE_DECIDE'] },
    { to: '/performance/setup', label: 'Performance setup', icon: Settings2, need: ['PERFORMANCE_CONFIGURE', 'PERFORMANCE_MANAGE'] },
  ] },
  { label: 'Administration', items: [
    { to: '/reference', label: 'Reference data', icon: SlidersHorizontal, need: ['ORG_VIEW'] },
    { to: '/person-form', label: 'Personal file setup', icon: FileCog, need: ['PERSON_FORM_ADMIN'] },
    { to: '/workflows', label: 'Approval workflows', icon: GitBranch, need: ['WORKFLOW_ADMIN'] },
    { to: '/users', label: 'Users', icon: UserCog, need: ['USER_ADMIN'] },
    { to: '/audit', label: 'Audit trail', icon: History, need: ['AUDIT_VIEW'] },
  ] },
];

/** Structure and cadre requests, for the list of all requests. */
export function useWaiting() {
  const can = useCan();
  const sets = useQuery({ queryKey: ['change-sets'], queryFn: () => api.get<ChangeSetSummary[]>('/org/change-sets'), enabled: can('ORG_VIEW') });
  const requests = useQuery({ queryKey: ['cadre-requests'], queryFn: () => api.get<CadreRequest[]>('/cadre/requests'), enabled: can('ORG_VIEW') });
  return { sets: sets.data ?? [], requests: requests.data ?? [], pending: sets.isPending || requests.isPending };
}

/** What the approval workflow says this user can decide now. */
export const useInbox = () => useQuery({ queryKey: ['workflow-inbox'], queryFn: () => api.get<InboxItem[]>('/workflow/tasks'), refetchInterval: 60_000 });

/** Closes a pop-up menu on a click outside it or on Escape. */
function useDismiss(open: boolean, close: () => void) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) return;
    const click = (e: MouseEvent) => { if (!ref.current?.contains(e.target as Node)) close(); };
    const key = (e: KeyboardEvent) => { if (e.key === 'Escape') close(); };
    document.addEventListener('mousedown', click);
    document.addEventListener('keydown', key);
    return () => { document.removeEventListener('mousedown', click); document.removeEventListener('keydown', key); };
  }, [open, close]);
  return ref;
}

const menuPanel = 'absolute top-full right-0 z-50 mt-2 rounded-xl border border-rule bg-white text-ink shadow-2xl';
const barButton = 'relative flex items-center gap-2 rounded-lg p-2 text-ink-2 hover:bg-canvas hover:text-ink';

/** New tasks and decisions on the user's requests. Checked every minute. */
function Notifications() {
  const { t } = useI18n();
  const [open, setOpen] = useState(false);
  const close = useCallback(() => setOpen(false), []);
  const ref = useDismiss(open, close);
  const navigate = useNavigate();
  const list = useQuery({ queryKey: ['notifications'], queryFn: () => api.get<NotificationInbox>('/notifications'), refetchInterval: 60_000 });
  const read = useSave((id: number) => api.post(`/notifications/${id}/read`));
  const readAll = useSave(() => api.post('/notifications/read-all'));
  const unread = list.data?.unread ?? 0;
  return (
    <div ref={ref} className="relative">
      <button onClick={() => setOpen(!open)} aria-expanded={open} aria-label={`${t('Notifications')}${unread ? `, ${unread} unread` : ''}`} title={t('Notifications')} className={barButton}>
        <Bell className="size-5" />
        {unread > 0 && <span className="absolute -top-0.5 -right-0.5 min-w-4.5 rounded-full bg-red-ink px-1 text-center text-[11px] leading-4.5 font-bold text-white">{unread > 99 ? '99+' : unread}</span>}
      </button>
      {open && (
        <div className={`${menuPanel} w-80 max-w-[calc(100vw-1.5rem)]`}>
          <div className="flex items-center justify-between border-b border-rule px-3 py-2">
            <p className="font-bold">{t('Notifications')}</p>
            {unread > 0 && <button className="link text-[13px]" onClick={() => readAll.mutate(undefined)}>{t('Mark all read')}</button>}
          </div>
          <ul className="max-h-96 divide-y divide-rule overflow-y-auto">
            {(list.data?.items ?? []).length === 0 && <li className="p-4 text-center text-ink-2">{t('No notifications.')}</li>}
            {(list.data?.items ?? []).map((n) => (
              <li key={n.id}>
                <button className={`flex w-full gap-2 px-3 py-2 text-left hover:bg-canvas ${n.read ? 'text-ink-2' : 'font-semibold'}`}
                  onClick={() => { if (!n.read) read.mutate(n.id); setOpen(false); if (n.link) navigate(n.link); }}>
                  <span className={`mt-1.5 size-2 shrink-0 rounded-full ${n.read ? 'bg-transparent' : 'bg-gold-bar'}`} />
                  <span>{n.title}<span className="block text-[12px] font-normal text-ink-2">{new Date(n.createdAt).toLocaleString('en-GB', { timeZone: 'Asia/Colombo' })}</span></span>
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}

function UserMenu({ onPassword, onSignOut }: { onPassword: () => void; onSignOut: () => void }) {
  const { t } = useI18n();
  const me = useMe();
  const [open, setOpen] = useState(false);
  const close = useCallback(() => setOpen(false), []);
  const ref = useDismiss(open, close);
  const initials = me.displayName.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0]).join('').toUpperCase() || '?';
  const item = 'flex w-full items-center gap-2.5 px-3 py-2 text-left hover:bg-canvas';
  return (
    <div ref={ref} className="relative">
      <button onClick={() => setOpen(!open)} aria-expanded={open} aria-haspopup="menu" className="flex items-center gap-2 rounded-lg py-1 pr-2 pl-1 hover:bg-canvas">
        <span className="grid size-8 place-items-center rounded-full bg-navy-deep text-[13px] font-bold text-gold-bright ring-2 ring-gold-pill">{initials}</span>
        <span className="hidden max-w-40 truncate font-semibold md:block">{me.displayName}</span>
        <ChevronDown className="hidden size-4 text-ink-2 md:block" />
      </button>
      {open && (
        <div role="menu" className={`${menuPanel} w-60 py-1`}>
          <div className="border-b border-rule px-3 pt-1.5 pb-2.5">
            <p className="font-semibold">{me.displayName}</p>
            <p className="text-[12.5px] text-ink-2">{me.username}</p>
          </div>
          <button role="menuitem" className={item} onClick={() => { close(); onPassword(); }}><KeyRound className="size-4 text-ink-2" /> {t('Change password')}</button>
          <button role="menuitem" className={`${item} text-red-ink`} onClick={() => { close(); onSignOut(); }}><LogOut className="size-4" /> {t('Sign out')}</button>
        </div>
      )}
    </div>
  );
}

const desktop = () => window.matchMedia('(min-width: 1024px)').matches;

function Shell() {
  const { t } = useI18n();
  const can = useCan();
  const client = useQueryClient();
  const inbox = useInbox();
  const waiting = inbox.data?.length ?? 0;
  const location = useLocation();
  /** Phones and tablets: the menu slides over the page. */
  const [open, setOpen] = useState(false);
  /** Desktop: the menu folds to a strip of icons. Remembered on this computer. */
  const [collapsed, setCollapsed] = useState(() => localStorage.getItem('hrms.menu') === 'collapsed');
  const [password, setPassword] = useState(false);
  useEffect(() => setOpen(false), [location.pathname]);
  useEffect(() => localStorage.setItem('hrms.menu', collapsed ? 'collapsed' : 'open'), [collapsed]);
  // Not useSave: that refetches every query, which would only race the sign-out with 401s.
  const signOut = useMutation({
    mutationFn: () => api.post('/auth/logout'),
    onSettled: () => signedOut(client),
  });

  const sections = nav.map((s) => ({ ...s, items: s.items.filter((n) => n.need.length === 0 || n.need.some(can)) })).filter((s) => s.items.length > 0);
  const matches = (to: string) => (to === '/' ? location.pathname === '/' : location.pathname === to || location.pathname.startsWith(`${to}/`));
  const here = sections.flatMap((s) => s.items.map((i) => ({ section: s.label, ...i }))).filter((i) => matches(i.to)).sort((a, b) => b.to.length - a.to.length)[0];
  const rail = collapsed && !open; // icons only; the phone menu always shows names
  const toggle = () => (desktop() ? setCollapsed(!collapsed) : setOpen(!open));

  return (
    <div className="flex min-h-dvh">
      <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:top-2 focus:left-2 focus:z-[80] focus:rounded-lg focus:bg-white focus:px-3 focus:py-2">Skip to content</a>
      {open && <div className="fixed inset-0 z-30 bg-ink/40 lg:hidden" onClick={() => setOpen(false)} />}
      <aside id="main-menu" className={`on-dark fixed inset-y-0 left-0 z-40 flex w-64 shrink-0 flex-col bg-navy-deep text-white shadow-xl transition-[width,translate] duration-200 lg:sticky lg:top-0 lg:h-dvh lg:translate-x-0 ${rail ? 'lg:w-[68px]' : 'lg:w-60'} ${open ? '' : '-translate-x-full'}`}>
        <div className={`flex items-center gap-2.5 border-b border-white/10 ${rail ? 'justify-center px-2 py-3' : 'px-4 py-3'}`}>
          <span className="shrink-0 rounded-lg bg-white p-1 shadow ring-2 ring-gold-bright/70"><img src="/ciaboc-logo.png" alt="CIABOC" className="h-9 w-auto" /></span>
          {!rail && <div className="min-w-0 flex-1">
            <p className="text-[17px] leading-tight font-extrabold tracking-[0.18em] text-gold-bright">HRMS</p>
            <p className="truncate text-[11px] tracking-wide text-white/55 uppercase">Human resources</p>
          </div>}
          <button onClick={() => setOpen(false)} aria-label={t('Close')} className="rounded-lg p-1.5 text-white/70 hover:bg-white/10 lg:hidden"><X className="size-5" /></button>
        </div>
        <nav aria-label="Main" className="flex-1 overflow-x-hidden overflow-y-auto px-2 py-3">
          {sections.map((s, i) => (
            <div key={s.label ?? 'top'} className={i > 0 ? 'mt-4' : ''}>
              {s.label && (rail
                ? <div className="mx-3 mb-2 border-t border-white/10" />
                : <p className="mb-1 px-2.5 text-[11px] font-bold tracking-[0.12em] text-white/40 uppercase">{t(s.label)}</p>)}
              <ul className="space-y-0.5">
                {s.items.map(({ to, label, icon: Icon }) => (
                  <li key={to}>
                    <NavLink to={to} end={to === '/' || to === '/performance' || to === '/recruitment'} title={rail ? t(label) : undefined}
                      className={({ isActive }) => `relative flex items-center gap-2.5 rounded-lg py-2 font-semibold ${rail ? 'justify-center px-0' : 'px-2.5'} ${isActive ? 'bg-white/[0.09] text-white shadow-[inset_3px_0_0_var(--color-gold)] [&>svg]:text-gold' : 'text-white/72 hover:bg-white/[0.05] hover:text-white'}`}>
                      <Icon className="size-4.5 shrink-0" />
                      {rail ? <span className="sr-only">{t(label)}</span> : <span className="flex-1 truncate">{t(label)}</span>}
                      {to === '/approvals' && waiting > 0 && (rail
                        ? <span className="absolute top-1 right-2 size-2 rounded-full bg-gold-bright" aria-label={`${waiting} waiting`} />
                        : <span className="rounded-full bg-gold-bright px-1.5 text-[12px] font-bold text-navy-deep">{waiting}</span>)}
                    </NavLink>
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </nav>
        {!rail && <p className="border-t border-white/10 px-4 py-2.5 text-[11px] leading-snug text-white/40">Commission to Investigate Allegations of Bribery or Corruption</p>}
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-20 flex h-14 items-center gap-2 border-b border-rule bg-white/95 px-3 backdrop-blur lg:px-4">
          <button onClick={toggle} aria-controls="main-menu" aria-expanded={desktop() ? !collapsed : open}
            aria-label={t(collapsed ? 'Expand menu' : 'Collapse menu')} title={t(collapsed ? 'Expand menu' : 'Collapse menu')} className={barButton}>
            <Menu className="size-5 lg:hidden" />
            {collapsed ? <PanelLeftOpen className="hidden size-5 lg:block" /> : <PanelLeftClose className="hidden size-5 lg:block" />}
          </button>
          <img src="/ciaboc-logo.png" alt="" className="h-8 w-auto lg:hidden" />
          <nav aria-label="Breadcrumb" className="hidden min-w-0 items-center gap-1.5 text-[13.5px] sm:flex">
            {here?.section && <><span className="text-ink-2">{t(here.section)}</span><ChevronRight className="size-3.5 text-ink-2/60" /></>}
            {here && <span className="truncate font-semibold text-navy-deep">{t(here.label)}</span>}
          </nav>
          <div className="ml-auto flex items-center gap-1.5 sm:gap-2">
            <LanguageSwitch />
            <Notifications />
            <span className="mx-0.5 hidden h-6 w-px bg-rule sm:block" />
            <UserMenu onPassword={() => setPassword(true)} onSignOut={() => signOut.mutate(undefined)} />
          </div>
        </header>
        <main id="main" className="min-w-0 flex-1">
          <Suspense fallback={<Loading />}>
            <Routes>
              {can('ORG_VIEW') && <>
                <Route path="/" element={<Overview />} />
                <Route path="/org" element={<OrgChart />} />
                <Route path="/posts" element={<Posts />} />
                <Route path="/cadre" element={<Cadre />} />
                <Route path="/cadre/requests/:id" element={<CadreRequestPage />} />
                <Route path="/employees" element={<Employees />} />
                <Route path="/reference" element={<Reference />} />
              </>}
              {can('PERSON_VIEW') && <>
                <Route path="/people" element={<People />} />
                <Route path="/people/:id" element={<PersonPage />} />
              </>}
              {can('PERSON_EDIT') && <Route path="/people/new" element={<NewPerson />} />}
              {can('PERSON_FORM_ADMIN') && <Route path="/person-form" element={<FormSetup />} />}
              {(can('RECRUITMENT_MANAGE') || can('RECRUITMENT_APPROVE') || can('AUDIT_VIEW')) && <Route path="/recruitment" element={<Recruitment />} />}
              {(can('RECRUITMENT_MANAGE') || can('RECRUITMENT_APPROVE') || can('VACANCY_CONFIGURE') || can('AUDIT_VIEW')) && <>
                <Route path="/vacancies" element={<Vacancies />} />
                <Route path="/vacancies/:id" element={<VacancyPage />} />
              </>}
              {(can('RECRUITMENT_MANAGE') || can('RECRUITMENT_APPROVE') || can('AUDIT_VIEW')) && <Route path="/recruitment/schemes" element={<Schemes />} />}
              <Route path="/recruitment/schemes/:id" element={<SchemePage />} />
              <Route path="/recruitment/:id" element={<AdvertPage />} />
              <Route path="/approvals" element={<Approvals />} />
              <Route path="/delegations" element={<Delegations />} />
              {can('WORKFLOW_ADMIN') && <Route path="/workflows" element={<WorkflowSetup />} />}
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
