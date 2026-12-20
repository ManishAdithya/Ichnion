import { useMutation, useQueryClient } from '@tanstack/react-query';
import { type ReactNode, useEffect, useState } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router';
import { CoreCanvas } from '../components/CoreCanvas';
import { Button, ButtonLink, ErrorNote, TextField } from '../components/ui';
import { ApiError, api, type Profile } from '../lib/api';
import { formValues } from '../lib/form';
import { STRATA } from '../lib/strata';
import { toast, toastError, useProfile } from '../lib/state';

const ROCK = [...STRATA].reverse().map((s, i) => ({ color: s.color, lithology: s.lithology, thickness: [1, 0.7, 1.2, 0.8, 1.1, 0.7, 0.9, 1][i] ?? 1 }));

function Panel({ title, intro, children, footer }: { title: string; intro?: ReactNode; children?: ReactNode; footer?: ReactNode }) {
  // The rock is decoration, so phones are spared the download.
  const [wide] = useState(() => matchMedia('(min-width: 1024px)').matches);
  return (
    <div className="mx-auto grid max-w-[104rem] items-center gap-8 px-4 py-10 sm:px-8 lg:min-h-[calc(100dvh-11rem)] lg:grid-cols-[minmax(0,29rem)_1fr]">
      <div className="mx-auto w-full max-w-md">
        <div className="slab p-6 sm:p-8">
          <h1 className="text-3xl leading-none sm:text-4xl"><span className="pressed" style={{ '--width': '112%' } as React.CSSProperties}>{title}</span></h1>
          {intro && <p className="mt-3 text-sm text-muted">{intro}</p>}
          {children && <div className="mt-6 space-y-5">{children}</div>}
        </div>
        {footer && <p className="mt-6 text-center text-sm text-muted">{footer}</p>}
      </div>
      {wide && <CoreCanvas sway interactive layers={ROCK} pose={{ distance: 10, pitch: 0.38, yaw: 0.7, gap: 0.07, offsetY: -0.03 }} className="h-[min(46rem,78vh)] w-full" />}
    </div>
  );
}

const fieldErrors = (error: unknown) => (error instanceof ApiError ? error.fields : {});
const hasFields = (error: unknown) => Object.keys(fieldErrors(error)).length > 0;
const linkClass = 'font-medium text-brand underline underline-offset-2';

/** Reads the one-time token from the URL fragment, then removes it from the address bar and history. */
function useToken() {
  const [token] = useState(() => new URLSearchParams(window.location.hash.slice(1)).get('token'));
  useEffect(() => {
    window.history.replaceState(window.history.state, '', window.location.pathname);
  }, []);
  return token;
}

function Resend({ email }: { email: string }) {
  const resend = useMutation({
    mutationFn: () => api.post('/auth/resend-verification', { email }),
    onSuccess: () => toast('If the address is waiting for confirmation, a new link is on its way'),
    onError: toastError,
  });
  return <Button variant="secondary" busy={resend.isPending} onClick={() => resend.mutate()}>Send the link again</Button>;
}

export function Login() {
  const me = useProfile();
  const client = useQueryClient();
  const navigate = useNavigate();
  const from = (useLocation().state as { from?: string } | null)?.from ?? '/app';
  const [email, setEmail] = useState('');
  const login = useMutation({
    mutationFn: (body: Record<string, string>) => api.post<Profile>('/auth/login', body),
    onSuccess: async (profile) => {
      client.clear();
      client.setQueryData(['me'], profile);
      await navigate(from, { replace: true });
    },
  });
  if (me.data && !login.isSuccess) return <Navigate to={from} replace />;
  const unverified = login.error instanceof ApiError && login.error.code === 'EMAIL_NOT_VERIFIED';
  return (
    <Panel title="Sign in" footer={<>New to Ichnion? <Link viewTransition className={linkClass} to="/register">Create an account</Link></>}>
      <form className="space-y-4" onSubmit={(e) => login.mutate(formValues(e))}>
        {login.error && <ErrorNote error={login.error} />}
        {unverified && <Resend email={email} />}
        <TextField label="Email" name="email" type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
        <TextField label="Password" name="password" type="password" autoComplete="current-password" required />
        <Button type="submit" busy={login.isPending} className="w-full">Sign in</Button>
        <p className="text-center text-sm"><Link viewTransition className={linkClass} to="/forgot-password">Forgot your password?</Link></p>
      </form>
    </Panel>
  );
}

export function Register() {
  const [email, setEmail] = useState('');
  const register = useMutation({ mutationFn: (body: Record<string, string>) => api.post('/auth/register', body) });
  if (register.isSuccess) {
    return (
      <Panel title="Check your email" intro={<>We sent a message to <strong className="text-ink">{email}</strong>. Open the link in it to finish setting up your account. It expires in 24 hours.</>}
        footer={<>Already confirmed? <Link viewTransition className={linkClass} to="/login">Sign in</Link></>}>
        <Resend email={email} />
      </Panel>
    );
  }
  const errors = fieldErrors(register.error);
  return (
    <Panel title="Create your account" footer={<>Already have an account? <Link viewTransition className={linkClass} to="/login">Sign in</Link></>}>
      <form className="space-y-4" onSubmit={(e) => register.mutate(formValues(e))}>
        {register.error && !hasFields(register.error) && <ErrorNote error={register.error} />}
        <TextField label="Name" name="displayName" autoComplete="name" required maxLength={80} error={errors.displayName} />
        <TextField label="Email" name="email" type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} error={errors.email} />
        <TextField label="Password" name="password" type="password" autoComplete="new-password" required minLength={10} hint="At least 10 characters. A few random words work well." error={errors.password} />
        <Button type="submit" busy={register.isPending} className="w-full">Create account</Button>
        <p className="text-xs text-muted">By creating an account you accept the <Link className="underline" to="/terms">terms</Link> and <Link className="underline" to="/privacy">privacy policy</Link>.</p>
      </form>
    </Panel>
  );
}

export function VerifyEmail() {
  const token = useToken();
  const verify = useMutation({ mutationFn: () => api.post('/auth/verify-email', { token }) });
  if (verify.isSuccess) {
    return <Panel title="Email confirmed" intro="Your account is ready."><ButtonLink to="/login">Sign in</ButtonLink></Panel>;
  }
  if (!token) return <Panel title="This link is incomplete" intro="Open the newest confirmation email and use the link in it." />;
  // A button, because mail scanners open links and would use up the token.
  return (
    <Panel title="Confirm your email" intro="One last step before you can sign in.">
      {verify.error && <ErrorNote error={verify.error} />}
      <Button busy={verify.isPending} onClick={() => verify.mutate()}>Confirm my email</Button>
    </Panel>
  );
}

export function ForgotPassword() {
  const forgot = useMutation({ mutationFn: (body: Record<string, string>) => api.post('/auth/forgot-password', body) });
  if (forgot.isSuccess) return <Panel title="Check your email" intro="If that address has an account, a reset link is on its way. It expires in 30 minutes." />;
  return (
    <Panel title="Reset your password" intro="We will email you a link to choose a new one.">
      <form className="space-y-4" onSubmit={(e) => forgot.mutate(formValues(e))}>
        {forgot.error && <ErrorNote error={forgot.error} />}
        <TextField label="Email" name="email" type="email" autoComplete="email" required />
        <Button type="submit" busy={forgot.isPending}>Send reset link</Button>
      </form>
    </Panel>
  );
}

export function ResetPassword() {
  const token = useToken();
  const reset = useMutation({ mutationFn: (body: Record<string, string>) => api.post('/auth/reset-password', { token, password: body.password }) });
  if (reset.isSuccess) {
    return <Panel title="Password changed" intro="Every other device has been signed out."><ButtonLink to="/login">Sign in</ButtonLink></Panel>;
  }
  if (!token) return <Panel title="This link is incomplete" intro="Ask for a new one."><ButtonLink to="/forgot-password">Reset password</ButtonLink></Panel>;
  return (
    <Panel title="Choose a new password">
      <form className="space-y-4" onSubmit={(e) => reset.mutate(formValues(e))}>
        {reset.error && !hasFields(reset.error) && <ErrorNote error={reset.error} />}
        <TextField label="New password" name="password" type="password" autoComplete="new-password" required minLength={10} hint="At least 10 characters." error={fieldErrors(reset.error).password} />
        <Button type="submit" busy={reset.isPending}>Change password</Button>
      </form>
    </Panel>
  );
}
