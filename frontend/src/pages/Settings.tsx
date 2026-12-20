import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { type FormEvent, useState } from 'react';
import { useNavigate } from 'react-router';
import { Badge, Button, Card, Checkbox, Dialog, ErrorNote, PageHeader, QueryView, SelectField, TextField } from '../components/ui';
import { ApiError, api, type Profile, type Sensitivity, type Session } from '../lib/api';
import { formValues } from '../lib/form';
import { dateTime, intervalLabel, relative, SENSITIVITY_LABEL } from '../lib/format';
import { toast, toastError, useConfig, useProfile } from '../lib/state';

export default function Settings() {
  const me = useProfile();
  if (!me.data) return null;
  return (
    <>
      <PageHeader title="Settings" />
      <div className="grid grid-cols-[minmax(0,1fr)] items-start gap-6 xl:grid-cols-[repeat(2,minmax(0,1fr))]">
        <Preferences key={me.data.id} profile={me.data} />
        <div className="space-y-6"><Password /><Sessions /><DeleteAccount /></div>
      </div>
    </>
  );
}

/** The standard choices plus the current value, which may have been set another way. */
const choices = (standard: number[], current: number) => [...new Set([...standard, current])].sort((a, b) => a - b);

function Preferences({ profile }: { profile: Profile }) {
  const client = useQueryClient();
  const config = useConfig();
  const [p, setP] = useState(profile);
  const set = <K extends keyof Profile>(key: K, value: Profile[K]) => setP((x) => ({ ...x, [key]: value }));
  const save = useMutation({
    mutationFn: () => {
      const { displayName, emailNotifications, emailMinScore, defaultIntervalMinutes, defaultSensitivity, retentionDays } = p;
      return api.put<Profile>('/me', { displayName, emailNotifications, emailMinScore, defaultIntervalMinutes, defaultSensitivity, retentionDays });
    },
    onSuccess: (saved) => { client.setQueryData(['me'], saved); toast('Settings saved'); },
  });
  return (
    <form onSubmit={(e: FormEvent) => { e.preventDefault(); save.mutate(); }}>
      <Card title="Profile and preferences">
        <div className="space-y-5 p-5">
          <TextField label="Name" required maxLength={80} value={p.displayName} onChange={(e) => set('displayName', e.target.value)} />
          <TextField label="Email" value={p.email} readOnly hint="This is the address you sign in with. It cannot be changed." className="bg-raised" />
          <Checkbox label="Email me about changes" checked={p.emailNotifications} onChange={(e) => set('emailNotifications', e.target.checked)} hint="Each monitor can also switch this off." />
          <SelectField label="Only email me when the relevance score is at least" value={p.emailMinScore} disabled={!p.emailNotifications} onChange={(e) => set('emailMinScore', Number(e.target.value))}>
            {choices([0, 25, 50, 75], p.emailMinScore).map((s) => <option key={s} value={s}>{s === 0 ? 'Any score' : s}</option>)}
          </SelectField>
          <SelectField label="Default check interval" value={p.defaultIntervalMinutes} onChange={(e) => set('defaultIntervalMinutes', Number(e.target.value))}>
            {(config.data?.intervals ?? [p.defaultIntervalMinutes]).map((i) => <option key={i} value={i}>{intervalLabel(i)}</option>)}
          </SelectField>
          <SelectField label="Default sensitivity" value={p.defaultSensitivity} onChange={(e) => set('defaultSensitivity', e.target.value as Sensitivity)}>
            {(Object.keys(SENSITIVITY_LABEL) as Sensitivity[]).map((s) => <option key={s} value={s}>{SENSITIVITY_LABEL[s]}</option>)}
          </SelectField>
          <SelectField label="Keep history for" value={p.retentionDays} onChange={(e) => set('retentionDays', Number(e.target.value))}
            hint={p.retentionDays < profile.retentionDays ? 'Shortening this permanently deletes older versions and changes soon after you save.' : 'The latest version of each page is always kept.'}>
            {choices([30, 90, 180, 365], p.retentionDays).map((d) => <option key={d} value={d}>{d} days</option>)}
          </SelectField>
          {save.error && <ErrorNote error={save.error} />}
          <Button type="submit" busy={save.isPending}>Save settings</Button>
        </div>
      </Card>
    </form>
  );
}

function Password() {
  const [done, setDone] = useState(0);
  const change = useMutation({
    mutationFn: (body: object) => api.post('/me/password', body),
    onSuccess: () => { toast('Password changed. Other devices were signed out'); setDone(done + 1); },
  });
  const fields = change.error instanceof ApiError ? change.error.fields : {};
  return (
    <Card title="Password">
      <form key={done} className="space-y-4 p-5" onSubmit={(e) => change.mutate(formValues(e))}>
        <TextField label="Current password" name="currentPassword" type="password" autoComplete="current-password" required />
        <TextField label="New password" name="newPassword" type="password" autoComplete="new-password" required minLength={10} hint="At least 10 characters." error={fields.newPassword} />
        {change.error && !fields.newPassword && <ErrorNote error={change.error} />}
        <Button type="submit" variant="secondary" busy={change.isPending}>Change password</Button>
      </form>
    </Card>
  );
}

function Sessions() {
  const client = useQueryClient();
  const sessions = useQuery({ queryKey: ['sessions'], queryFn: () => api.get<Session[]>('/me/sessions') });
  const revoke = useMutation({
    mutationFn: (id: string) => api.delete(`/me/sessions/${id}`),
    onSuccess: () => client.invalidateQueries({ queryKey: ['sessions'] }), onError: toastError,
  });
  return (
    <Card title="Where you are signed in">
      <QueryView query={sessions} rows={2}>
        {(list) => (
          <ul className="divide-y divide-line text-sm">
            {list.map((s) => (
              <li key={s.id} className="flex items-center justify-between gap-4 px-5 py-3.5">
                <div className="min-w-0">
                  <p className="truncate font-medium">{s.userAgent ?? 'Unknown device'}</p>
                  <p className="text-muted">{s.ipAddress}, since {dateTime(s.createdAt)}, active {relative(s.lastSeenAt)}</p>
                </div>
                {s.current ? <Badge tone="brand">This device</Badge> : <Button variant="secondary" onClick={() => revoke.mutate(s.id)}>Sign out</Button>}
              </li>
            ))}
          </ul>
        )}
      </QueryView>
    </Card>
  );
}

function DeleteAccount() {
  const [open, setOpen] = useState(false);
  const client = useQueryClient();
  const navigate = useNavigate();
  const remove = useMutation({
    mutationFn: (body: object) => api.post('/me/delete', body),
    onSuccess: async () => { await navigate('/'); client.clear(); toast('Your account was deleted'); },
  });
  return (
    <Card title="Delete account">
      <div className="space-y-4 p-5 text-sm">
        <p className="text-muted">Deletes your monitors, stored versions, notifications and everything you shared publicly.</p>
        <Button variant="danger" onClick={() => setOpen(true)}>Delete my account</Button>
      </div>
      <Dialog title="Delete your account?" open={open} onClose={() => setOpen(false)}>
        <form className="space-y-4" onSubmit={(e) => remove.mutate(formValues(e))}>
          <p className="text-sm text-muted">This cannot be undone. Enter your password to confirm.</p>
          {remove.error && <ErrorNote error={remove.error} />}
          <TextField label="Password" name="password" type="password" autoComplete="current-password" required />
          <div className="flex justify-end gap-2">
            <Button variant="secondary" onClick={() => setOpen(false)}>Keep my account</Button>
            <Button type="submit" variant="danger" busy={remove.isPending}>Delete account</Button>
          </div>
        </form>
      </Dialog>
    </Card>
  );
}
