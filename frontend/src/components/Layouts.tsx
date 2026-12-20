import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Bell, Compass, FolderOpen, History, LayoutDashboard, LogOut, Menu, Monitor as MonitorIcon, Moon, Radar, Settings, ShieldCheck, Sun, X,
} from 'lucide-react';
import { Suspense, useEffect, useState } from 'react';
import { Link, Navigate, NavLink, Outlet, useLocation, useNavigate } from 'react-router';
import { api, PREVIEW_ONLY } from '../lib/api';
import { toastError, useProfile, useTheme } from '../lib/state';
import { STRATA } from '../lib/strata';
import { LithologyPattern } from './Rock';
import { ButtonLink, ErrorNote, Loading } from './ui';

const Logo = () => (
  <span className="squeeze inline-flex items-center gap-2.5 font-display text-xl font-extrabold">
    <img src="/icon.svg" alt="" className="size-8" /><span className="squeeze" style={{ '--width': '118%' } as React.CSSProperties}>Ichnion</span>
  </span>
);

function ThemeToggle({ className = 'text-muted hover:bg-raised hover:text-ink' }: { className?: string }) {
  const { theme, setTheme } = useTheme();
  const next = theme === 'system' ? 'light' : theme === 'light' ? 'dark' : 'system';
  const Icon = theme === 'system' ? MonitorIcon : theme === 'light' ? Sun : Moon;
  return (
    <button type="button" onClick={() => setTheme(next)} aria-label={`Theme: ${theme}. Switch to ${next}`} title={`Theme: ${theme}`}
      className={`group rounded-[6px] p-2 transition-colors ${className}`}>
      <Icon className="size-5 transition-transform duration-500 ease-settle group-hover:rotate-45" aria-hidden />
    </button>
  );
}

const NAV = [
  { to: '/app', label: 'Dashboard', icon: LayoutDashboard, end: true },
  { to: '/app/monitors', label: 'Monitors', icon: Radar },
  { to: '/app/changes', label: 'Changes', icon: History },
  { to: '/app/notifications', label: 'Notifications', icon: Bell },
  { to: '/app/collections', label: 'Collections', icon: FolderOpen },
  { to: '/explore', label: 'Explore', icon: Compass },
  { to: '/app/settings', label: 'Settings', icon: Settings },
];

const SkipLink = () => (
  <a href="#content" className="sr-only z-50 rounded bg-brand px-3 py-2 text-on-brand focus:not-sr-only focus:fixed focus:top-2 focus:left-2">
    Skip to content
  </a>
);

export function AppLayout() {
  const me = useProfile();
  const location = useLocation();
  const navigate = useNavigate();
  const client = useQueryClient();
  const [menu, setMenu] = useState(false);
  const unread = useQuery({
    queryKey: ['notifications', 'unread-count'],
    queryFn: () => api.get<{ count: number }>('/notifications/unread-count'),
    refetchInterval: 30_000,
    enabled: Boolean(me.data),
  });
  const count = unread.data?.count ?? 0;
  const { refetch } = unread;
  const signedIn = Boolean(me.data);
  useEffect(() => {
    if (signedIn) void refetch();
  }, [location.pathname, signedIn, refetch]);

  if (me.data === undefined) {
    return me.error ? <div className="mx-auto max-w-lg p-8"><ErrorNote error={me.error} retry={() => void me.refetch()} /></div> : <Loading />;
  }
  if (me.data === null) return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;

  const signOut = async () => {
    try {
      await api.post('/auth/logout');
      await navigate('/', { viewTransition: true });
      client.clear();
    } catch (e) {
      toastError(e);
    }
  };
  const items = me.data.role === 'ADMIN' ? [...NAV, { to: '/app/moderation', label: 'Moderation', icon: ShieldCheck }] : NAV;

  return (
    <div className="min-h-dvh lg:grid lg:grid-cols-[15.5rem_1fr]">
      <SkipLink />
      <aside className="flex flex-col bg-page lg:sticky lg:top-0 lg:h-dvh">
        <div className="flex items-center justify-between px-5 py-4">
          <Link viewTransition to="/app" aria-label="Ichnion dashboard"><Logo /></Link>
          <button type="button" className="rounded p-1.5 text-muted hover:bg-raised lg:hidden" onClick={() => setMenu(!menu)}
            aria-expanded={menu} aria-controls="nav" aria-label="Menu">
            {menu ? <X className="size-5" /> : <Menu className="size-5" />}
          </button>
        </div>
        <div id="nav" className={`${menu ? 'flex' : 'hidden'} min-h-0 flex-1 flex-col overflow-y-auto lg:flex`}>
          <nav aria-label="Main" className="settle flex flex-1 flex-col pt-3">
            {items.map(({ to, label, icon: Icon, ...rest }, i) => {
              const { color, text, lithology } = STRATA[i % STRATA.length] as (typeof STRATA)[number];
              return (
                <NavLink key={to} to={to} viewTransition onClick={() => setMenu(false)} {...rest} style={{ background: color }}
                  className={({ isActive }) => `bed group relative flex min-h-12 items-end gap-3 px-5 py-3 text-sm font-semibold transition-[flex-grow] duration-500 ease-slide ${text === 'ink' ? 'text-[#24122b]' : 'text-[#fdf3f1]'} ${isActive ? 'grow-[2.6]' : 'grow hover:grow-[1.7]'}`}>
                  {({ isActive }) => (
                    <>
                      <svg aria-hidden viewBox="0 0 240 12" preserveAspectRatio="none" className="absolute inset-x-0 -top-[11px] h-3 w-full">
                        <path fill={color} d={i % 2 ? 'M0 8C40 2 70 2 120 6s80 6 120-1v7H0Z' : 'M0 3c50 8 80 7 125 3s75-5 115 2v4H0Z'} />
                      </svg>
                      <LithologyPattern kind={lithology} className={`lithology-clear ${isActive ? 'opacity-45!' : 'opacity-25!'}`} />
                      <Icon className="relative size-5 shrink-0" aria-hidden />
                      <span className={`squeeze relative flex-1 font-display text-[15px] ${isActive ? 'font-extrabold' : ''}`} style={{ '--width': isActive ? '122%' : '96%' } as React.CSSProperties}>{label}</span>
                      {label === 'Notifications' && count > 0 && (
                        <span key={count} className="pressed relative rounded-full bg-[#f0b7a4] px-2 py-0.5 text-xs text-[#24122b] tabular-nums">
                          {count > 99 ? '99+' : count}<span className="sr-only"> unread</span>
                        </span>
                      )}
                    </>
                  )}
                </NavLink>
              );
            })}
          </nav>
          <div className="bg-[#24122b] px-5 pt-4 pb-3 text-[#f3edf2]">
            <p className="truncate text-sm font-semibold">{me.data.displayName}</p>
            <p className="truncate text-xs text-[#c9bdcc]">{me.data.email}</p>
            <div className="mt-2 -ml-2 flex items-center justify-between">
              <button type="button" onClick={() => void signOut()} className="flex items-center gap-2 rounded-[6px] px-2 py-2 text-sm text-[#e2d8e4] transition-colors hover:bg-white/15">
                <LogOut className="size-4" aria-hidden />Sign out
              </button>
              <ThemeToggle className="text-[#e2d8e4] hover:bg-white/15" />
            </div>
          </div>
        </div>
      </aside>
      <main id="content" tabIndex={-1} className="mx-auto w-full max-w-[100rem] min-w-0 px-4 py-6 outline-none sm:px-10 sm:py-10">
        <Suspense fallback={<Loading />}><Outlet /></Suspense>
      </main>
    </div>
  );
}

export function PublicLayout() {
  const me = useProfile();
  return (
    <div className="flex min-h-dvh flex-col">
      <SkipLink />
      {PREVIEW_ONLY && (
        <p className="relative z-20 bg-tint px-4 py-2 text-center text-sm text-ink">
          Preview of the interface. Accounts and monitoring are not switched on here yet. <a className="font-semibold underline" href="https://github.com/ManishAdithya/Ichnion">Run it yourself</a>
        </p>
      )}
      <header className="relative z-20 bg-page">
        <div className="mx-auto flex max-w-[104rem] items-center justify-between gap-3 px-4 py-3 sm:px-8">
          <Link viewTransition to="/" aria-label="Ichnion home"><Logo /></Link>
          <nav aria-label="Main" className="flex items-center gap-1">
            <Link viewTransition to="/explore" className="rounded-lg px-2.5 py-2 text-sm font-medium text-muted hover:text-ink">Explore</Link>
            <ThemeToggle />
            {me.data ? <ButtonLink to="/app">Dashboard</ButtonLink> : (
              <>
                <Link viewTransition to="/login" className="rounded-lg px-2.5 py-2 text-sm font-medium text-muted hover:text-ink">Sign in</Link>
                <ButtonLink to="/register" className="max-sm:hidden">Create account</ButtonLink>
              </>
            )}
          </nav>
        </div>
      </header>
      <main id="content" tabIndex={-1} className="flex-1 outline-none"><Suspense fallback={<Loading />}><Outlet /></Suspense></main>
      <footer className="relative z-10 bg-page">
        <div className="mx-auto flex max-w-[104rem] flex-wrap gap-x-6 gap-y-2 px-4 py-6 text-sm text-muted sm:px-8">
          <span className="mr-auto">Ichnion</span>
          <Link viewTransition to="/privacy" className="hover:text-ink">Privacy</Link>
          <Link viewTransition to="/terms" className="hover:text-ink">Terms</Link>
          <Link viewTransition to="/bot" className="hover:text-ink">About our bot</Link>
        </div>
      </footer>
    </div>
  );
}
