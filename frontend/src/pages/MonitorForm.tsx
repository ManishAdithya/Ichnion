import { useMutation, useQuery } from '@tanstack/react-query';
import { Eye, Loader2 } from 'lucide-react';
import { type FormEvent, useState } from 'react';
import { useNavigate, useParams } from 'react-router';
import { JobFieldsTable } from '../components/JobFieldsTable';
import { Button, ButtonLink, Card, Checkbox, Empty, ErrorNote, PageHeader, QueryView, SelectField, TextField } from '../components/ui';
import { ApiError, api, type Category, type Config, type Monitor, type MonitorInput, type MonitorKind, type Preview, type Profile, type Sensitivity } from '../lib/api';
import { CATEGORIES, CATEGORY_LABEL, intervalLabel, SENSITIVITY_LABEL } from '../lib/format';
import { toast, useConfig, useProfile, useRefresh } from '../lib/state';

const PREVIEW_TIMEOUT_MS = 90_000;

export default function MonitorForm() {
  const { id } = useParams();
  const me = useProfile();
  const config = useConfig();
  const existing = useQuery({ queryKey: ['monitor', id], queryFn: () => api.get<Monitor>(`/monitors/${id}`), enabled: Boolean(id), staleTime: Infinity });
  return (
    <>
      <PageHeader title={id ? 'Edit monitor' : 'Add monitor'} description="Choose a public page, check what will be watched, then save." />
      <QueryView query={config}>
        {(c) => me.data && (id
          ? <QueryView query={existing}>{(m) => <Form key={m.id} config={c} profile={me.data as Profile} monitor={m} />}</QueryView>
          : <Form config={c} profile={me.data} />)}
      </QueryView>
    </>
  );
}

function initial(profile: Profile, monitor?: Monitor): MonitorInput {
  if (monitor) return { ...monitor, cssSelector: monitor.cssSelector ?? '' };
  return {
    name: '', url: '', kind: 'GENERAL', intervalMinutes: profile.defaultIntervalMinutes, cssSelector: '', renderJs: false,
    sensitivity: profile.defaultSensitivity, keywords: [], categories: [], notifyInApp: true, notifyEmail: profile.emailNotifications,
  };
}

async function runPreview(input: MonitorInput): Promise<Preview> {
  const { url, cssSelector, renderJs, kind } = input;
  const { id } = await api.post<{ id: string }>('/previews', { url, cssSelector, renderJs, kind });
  const deadline = Date.now() + PREVIEW_TIMEOUT_MS;
  while (Date.now() < deadline) {
    await new Promise((resolve) => setTimeout(resolve, 1000));
    const preview = await api.get<Preview>(`/previews/${id}`);
    if (preview.status !== 'PENDING') return preview;
  }
  throw new Error('The preview is taking longer than usual. Try again in a minute');
}

function Form({ config, profile, monitor }: { config: Config; profile: Profile; monitor?: Monitor }) {
  const navigate = useNavigate();
  const refresh = useRefresh();
  const [input, setInput] = useState(() => initial(profile, monitor));
  const [keywords, setKeywords] = useState(input.keywords.join(', '));
  const [previewed, setPreviewed] = useState('');
  const set = <K extends keyof MonitorInput>(key: K, value: MonitorInput[K]) => setInput((i) => ({ ...i, [key]: value }));
  const source = JSON.stringify([input.url.trim(), input.cssSelector, input.renderJs, input.kind]);
  const unchangedSource = monitor !== undefined && source === JSON.stringify([monitor.url, monitor.cssSelector ?? '', monitor.renderJs, monitor.kind]);

  const preview = useMutation({
    mutationFn: () => runPreview(input),
    onSuccess: (result) => {
      if (result.status !== 'SUCCEEDED') return;
      setPreviewed(source);
      if (!input.name && result.result?.title) set('name', result.result.title.slice(0, 120));
    },
  });
  const save = useMutation({
    mutationFn: () => {
      const body = { ...input, url: input.url.trim(), keywords: keywords.split(',').map((k) => k.trim()).filter(Boolean) };
      return monitor ? api.put<Monitor>(`/monitors/${monitor.id}`, body) : api.post<Monitor>('/monitors', body);
    },
    onSuccess: async (saved) => {
      await refresh();
      toast(monitor ? 'Monitor saved' : 'Monitor added. The first check is running');
      await navigate(`/app/monitors/${saved.id}`);
    },
  });
  const errors = save.error instanceof ApiError ? save.error.fields : {};
  const ready = previewed === source || unchangedSource;
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (ready) save.mutate(); else preview.mutate();
  };

  return (
    <form onSubmit={submit} className="grid items-start gap-6 lg:grid-cols-[3fr_4fr]">
      <div className="space-y-6">
        <Card title="Page">
          <div className="space-y-4 p-5">
            <TextField label="Address" type="url" inputMode="url" placeholder="https://" required maxLength={2048} value={input.url} onChange={(e) => set('url', e.target.value)} error={errors.url} />
            <SelectField label="What kind of page is it?" value={input.kind} onChange={(e) => set('kind', e.target.value as MonitorKind)}
              hint={input.kind === 'JOB' ? 'Also reads graduation year, CGPA, backlogs, deadline, skills and location.' : undefined}>
              <option value="GENERAL">Any web page</option><option value="JOB">Job or recruitment page</option>
            </SelectField>
            <TextField label="Only watch part of the page (optional)" placeholder="#pricing" maxLength={500} value={input.cssSelector} onChange={(e) => set('cssSelector', e.target.value)} hint="A CSS selector. Leave empty to watch the whole page." error={errors.cssSelector} />
            <Checkbox label="Run the page's JavaScript" checked={input.renderJs} disabled={!config.renderEnabled} onChange={(e) => set('renderJs', e.target.checked)}
              hint={config.renderEnabled ? 'Slower. Use it if the preview comes back empty.' : 'Not enabled on this server.'} />
            <Button variant="secondary" busy={preview.isPending} disabled={!input.url} onClick={() => preview.mutate()}>{!preview.isPending && <Eye className="size-4" aria-hidden />}Preview content</Button>
          </div>
        </Card>
        <Card title="Monitoring">
          <div className="space-y-4 p-5">
            <TextField label="Name" required maxLength={120} value={input.name} onChange={(e) => set('name', e.target.value)} hint="Only you see this." error={errors.name} />
            <SelectField label="How often" value={input.intervalMinutes} onChange={(e) => set('intervalMinutes', Number(e.target.value))} hint="A check can start a few minutes after it is due.">
              {config.intervals.map((i) => <option key={i} value={i}>{intervalLabel(i)}</option>)}
            </SelectField>
            <SelectField label="Sensitivity" value={input.sensitivity} onChange={(e) => set('sensitivity', e.target.value as Sensitivity)} hint="Every change is recorded. This only decides what you are notified about.">
              {(Object.keys(SENSITIVITY_LABEL) as Sensitivity[]).map((s) => <option key={s} value={s}>{SENSITIVITY_LABEL[s]}</option>)}
            </SelectField>
            <TextField label="Keywords (optional)" placeholder="refund, deadline" value={keywords} onChange={(e) => setKeywords(e.target.value)} hint="Separate with commas. A change that mentions one always notifies you." error={errors.keywords} />
            <fieldset>
              <legend className="text-sm font-medium">Changes that matter most to you</legend>
              <div className="mt-2 grid grid-cols-2 gap-2">
                {CATEGORIES.filter((c) => c !== 'GENERAL').map((c) => (
                  <Checkbox key={c} label={CATEGORY_LABEL[c]} checked={input.categories.includes(c)}
                    onChange={(e) => set('categories', e.target.checked ? [...input.categories, c] : input.categories.filter((x: Category) => x !== c))} />
                ))}
              </div>
            </fieldset>
            <fieldset className="space-y-2">
              <legend className="mb-2 text-sm font-medium">Notify me</legend>
              <Checkbox label="In Ichnion" checked={input.notifyInApp} onChange={(e) => set('notifyInApp', e.target.checked)} />
              <Checkbox label="By email" checked={input.notifyEmail} onChange={(e) => set('notifyEmail', e.target.checked)} hint={profile.emailNotifications ? undefined : 'Email is switched off in your settings.'} />
            </fieldset>
          </div>
        </Card>
        {save.error && <ErrorNote error={save.error} />}
        <div className="flex flex-wrap items-center gap-3">
          <Button type="submit" busy={save.isPending} disabled={!ready}>{monitor ? 'Save changes' : 'Start monitoring'}</Button>
          <ButtonLink variant="ghost" to={monitor ? `/app/monitors/${monitor.id}` : '/app/monitors'}>Cancel</ButtonLink>
          {!ready && <p className="text-sm text-muted">Preview the page first.</p>}
        </div>
      </div>
      <PreviewPane preview={preview.data} pending={preview.isPending} error={preview.error} kind={input.kind} stale={Boolean(preview.data) && previewed !== source} />
    </form>
  );
}

function PreviewPane({ preview, pending, error, kind, stale }: { preview: Preview | undefined; pending: boolean; error: unknown; kind: MonitorKind; stale: boolean }) {
  const result = preview?.result;
  return (
    <Card title="Preview" className="lg:sticky lg:top-6">
      <div aria-live="polite">
        {pending && <Empty icon={<Loader2 className="size-6 animate-spin" />} title="Reading the page">This usually takes a few seconds.</Empty>}
        {!pending && error !== null && <div className="p-5"><ErrorNote error={error} /></div>}
        {!pending && preview?.status === 'FAILED' && <div className="p-5"><ErrorNote error={new Error(preview.errorMessage ?? 'The page could not be read')} /></div>}
        {!pending && !preview && error === null && <Empty icon={<Eye className="size-7" />} title="See what will be watched">Enter an address and choose Preview content.</Empty>}
        {!pending && result && (
          <>
            {stale && <p className="border-b border-line bg-warn-bg px-5 py-2 text-sm text-warn">You changed the page settings. Preview again to refresh this.</p>}
            <div className="border-b border-line px-5 py-3 text-sm">
              <p className="font-medium">{result.title || 'Untitled page'}</p>
              <p className="truncate text-muted">{result.finalUrl}</p>
            </div>
            {kind === 'JOB' && <div className="border-b border-line"><JobFieldsTable fields={result.jobFields} /></div>}
            <div className="max-h-[32rem] overflow-y-auto px-5 py-4 text-sm" role="region" aria-label="Page text" tabIndex={0}>{result.lines.map((line, i) => <p key={i} className="py-0.5 [overflow-wrap:anywhere]">{line}</p>)}</div>
            <p className="border-t border-line px-5 py-2.5 text-xs text-muted">{result.totalLines > result.lines.length ? `First ${result.lines.length} of ${result.totalLines} lines` : `${result.totalLines} ${result.totalLines === 1 ? 'line' : 'lines'}`} of text</p>
          </>
        )}
      </div>
    </Card>
  );
}
