import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { type ComponentType, StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { createBrowserRouter, Outlet, ScrollRestoration } from 'react-router';
import { RouterProvider } from 'react-router/dom';
import { AppLayout, PublicLayout } from './components/Layouts';
import { Button, Empty, Loading, Toasts } from './components/ui';
import './index.css';
import { ApiError } from './lib/api';
import { useApplyTheme } from './lib/state';
import { Landing } from './pages/Landing';
import { NotFound } from './pages/NotFound';

const auth = () => import('./pages/Auth');
const legal = () => import('./pages/Legal');
const explore = () => import('./pages/Explore');
const collections = () => import('./pages/Collections');

/** Route code is fetched before the old page leaves, so a transition never shows a spinner. */
const page = (load: () => Promise<{ default: ComponentType }>) => () => load().then((m) => ({ Component: m.default }));

const client = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 10_000,
      // A refusal will not change by asking again; a network or server fault might.
      retry: (count, error) => count < 2 && !(error instanceof ApiError && error.status >= 400 && error.status < 500),
    },
  },
});

/** Shown when a page's code cannot be loaded or it fails to render. */
function RouteFailure() {
  return <Empty title="This page stopped working" action={<Button onClick={() => window.location.reload()}>Reload the page</Button>}>Your data is safe.</Empty>;
}

function App() {
  useApplyTheme();
  return <><Outlet /><Toasts /><ScrollRestoration /></>;
}

const router = createBrowserRouter([{
  Component: App,
  HydrateFallback: Loading,
  ErrorBoundary: RouteFailure,
  children: [
    {
      Component: PublicLayout,
      children: [
        { index: true, Component: Landing },
        { path: 'login', lazy: () => auth().then((m) => ({ Component: m.Login })) },
        { path: 'register', lazy: () => auth().then((m) => ({ Component: m.Register })) },
        { path: 'verify-email', lazy: () => auth().then((m) => ({ Component: m.VerifyEmail })) },
        { path: 'forgot-password', lazy: () => auth().then((m) => ({ Component: m.ForgotPassword })) },
        { path: 'reset-password', lazy: () => auth().then((m) => ({ Component: m.ResetPassword })) },
        { path: 'explore', lazy: () => explore().then((m) => ({ Component: m.Explore })) },
        { path: 'explore/:slug', lazy: () => explore().then((m) => ({ Component: m.PublicRecord })) },
        { path: 'privacy', lazy: () => legal().then((m) => ({ Component: m.Privacy })) },
        { path: 'terms', lazy: () => legal().then((m) => ({ Component: m.Terms })) },
        { path: 'bot', lazy: () => legal().then((m) => ({ Component: m.Bot })) },
        { path: '*', Component: NotFound },
      ],
    },
    {
      path: 'app',
      Component: AppLayout,
      children: [
        { index: true, lazy: page(() => import('./pages/Dashboard')) },
        { path: 'monitors', lazy: page(() => import('./pages/Monitors')) },
        { path: 'monitors/new', lazy: page(() => import('./pages/MonitorForm')) },
        { path: 'monitors/:id', lazy: page(() => import('./pages/MonitorDetail')) },
        { path: 'monitors/:id/edit', lazy: page(() => import('./pages/MonitorForm')) },
        { path: 'monitors/:id/compare', lazy: page(() => import('./pages/Compare')) },
        { path: 'changes', lazy: page(() => import('./pages/Changes')) },
        { path: 'changes/:id', lazy: page(() => import('./pages/ChangeDetail')) },
        { path: 'notifications', lazy: page(() => import('./pages/Notifications')) },
        { path: 'collections', lazy: () => collections().then((m) => ({ Component: m.Collections })) },
        { path: 'collections/:id', lazy: () => collections().then((m) => ({ Component: m.CollectionDetail })) },
        { path: 'settings', lazy: page(() => import('./pages/Settings')) },
        { path: 'moderation', lazy: page(() => import('./pages/Moderation')) },
        { path: '*', Component: NotFound },
      ],
    },
  ],
}]);

createRoot(document.getElementById('root') as HTMLElement).render(
  <StrictMode>
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
);
