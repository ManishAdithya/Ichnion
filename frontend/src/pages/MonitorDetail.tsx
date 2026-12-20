import { useMutation, useQuery } from '@tanstack/react-query';
import { ExternalLink, GitCompareArrows } from 'lucide-react';
import { type ReactNode, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { ChangeCore } from '../components/ChangeCore';
import { ChangeRow } from '../components/ChangeRow';
import { JobFieldsTable } from '../components/JobFieldsTable';
import { Badge, Button, ButtonLink, Card, Dialog, Empty, ErrorNote, PageHeader, Pagination, QueryView, StatusBadge, Tabs } from '../components/ui';
import { api, type ChangeItem, type Collection, type Job, type Monitor, type Page, type Snapshot } from '../lib/api';
import { bytes, dateTime, intervalLabel, relative, safeHref } from '../lib/format';
import { toast, toastError, useRefresh } from '../lib/state';

const TABS = [{ key: 'Timeline', label: 'Timeline' }, { key: 'Snapshots', label: 'Snapshots' }, { key: 'Checks', label: 'Checks' }] as const;

export default function MonitorDetail() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const refresh = useRefresh();
  const [tab, setTab] = useState<(typeof TABS)[number]['key']>('Timeline');
  const [deleting, setDeleting] = useState(false);
  const monitor = useQuery({
    queryKey: ['monitor', id, 'live'], queryFn: () => api.get<Monitor>(`/monitors/${id}`),
    refetchInterval: (q) => (q.state.data?.checking ? 2000 : 30_000),
  });
  const version = `${monitor.data?.checking}-${monitor.data?.lastCheckedAt}`;
  const act = useMutation({
    mutationFn: (action: 'check' | 'pause' | 'resume') => api.post(`/monitors/${id}/${action}`),
    onSuccess: async (_, action) => {
      await refresh();
      toast({ check: 'Checking now', pause: 'Monitor paused', resume: 'Monitor resumed' }[action]);
    },
    onError: toastError,
  });
  const remove = useMutation({
    mutationFn: () => api.delete(`/monitors/${id}`),
    onSuccess: async () => {
      await navigate('/app/monitors');
      await refresh();
      toast('Monitor deleted');
    },
    onError: toastError,
  });

  return (
    <QueryView query={monitor}>
      {(m) => (
        <>
          <PageHeader title={m.name} description={
            <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
              <StatusBadge status={m.status} checking={m.checking} failing={Boolean(m.lastErrorCode)} />
              <a href={safeHref(m.url)} target="_blank" rel="noreferrer noopener" className="inline-flex min-w-0 items-center gap-1 hover:underline [overflow-wrap:anywhere]">{m.url}<ExternalLink className="size-3.5 shrink-0" aria-hidden /><span className="sr-only">(opens in a new tab)</span></a>
            </span>
          } actions={
            <>
              <Button busy={act.isPending && act.variables === 'check'} disabled={m.checking} onClick={() => act.mutate('check')}>Check now</Button>
              {m.status === 'ACTIVE'
                ? <Button variant="secondary" onClick={() => act.mutate('pause')}>Pause</Button>
                : <Button variant="secondary" onClick={() => act.mutate('resume')}>Resume</Button>}
              <ButtonLink variant="secondary" to={`/app/monitors/${id}/edit`}>Edit</ButtonLink>
              <Button variant="danger" onClick={() => setDeleting(true)}>Delete</Button>
            </>
          } />
          {m.lastErrorMessage && (
            <div className="mb-6"><ErrorNote error={new Error(m.status === 'SUSPENDED'
              ? `Stopped after ${m.consecutiveFailures} failed checks in a row. ${m.lastErrorMessage}. Fix the settings, then resume.`
              : `The last check failed: ${m.lastErrorMessage}. Ichnion will try again at the next scheduled time.`)} /></div>
          )}
          <dl className={`slab mb-8 grid grid-cols-2 gap-px overflow-hidden bg-line! text-sm lg:grid-cols-4 ${m.checking ? 'drill' : ''}`}>
            <Fact label="Checked">{m.lastCheckedAt ? <time dateTime={m.lastCheckedAt} title={dateTime(m.lastCheckedAt)}>{relative(m.lastCheckedAt)}</time> : 'Not yet'}</Fact>
            <Fact label="Next check">{m.status === 'ACTIVE' ? <time dateTime={m.nextCheckAt} title={dateTime(m.nextCheckAt)}>{relative(m.nextCheckAt)}</time> : 'Stopped'} <span className="text-muted">({intervalLabel(m.intervalMinutes).toLowerCase()})</span></Fact>
            <Fact label="Versions kept">{m.snapshotCount}</Fact>
            <Fact label="Keywords">{m.keywords.length ? m.keywords.join(', ') : 'None'}</Fact>
          </dl>
          <Collections monitor={m} />
          <div className="mb-5"><Tabs items={TABS} value={tab} onChange={setTab} label="Monitor history" panel="panel" /></div>
          <div role="tabpanel" id="panel" aria-labelledby={`tab-${tab}`}>
            {tab === 'Timeline' && <Timeline monitor={m} version={version} />}
            {tab === 'Snapshots' && <Snapshots monitor={m} version={version} />}
            {tab === 'Checks' && <Checks id={id} version={version} />}
          </div>
          <Dialog title="Delete this monitor?" open={deleting} onClose={() => setDeleting(false)}>
            <p className="text-sm text-muted">This removes {m.name}, its {m.snapshotCount} stored versions and its change history. It cannot be undone. Records you shared publicly stay until you unshare them.</p>
            <div className="mt-6 flex justify-end gap-2">
              <Button variant="secondary" onClick={() => setDeleting(false)}>Keep it</Button>
              <Button variant="danger" busy={remove.isPending} onClick={() => remove.mutate()}>Delete monitor</Button>
            </div>
          </Dialog>
        </>
      )}
    </QueryView>
  );
}

const Fact = ({ label, children }: { label: string; children: ReactNode }) => (
  <div className="min-w-0 bg-surface px-5 py-3"><dt className="text-muted">{label}</dt><dd className="mt-0.5 font-medium break-words">{children}</dd></div>
);

function Collections({ monitor }: { monitor: Monitor }) {
  const refresh = useRefresh();
  const collections = useQuery({ queryKey: ['collections'], queryFn: () => api.get<Collection[]>('/collections') });
  const toggle = useMutation({
    mutationFn: ({ id, add }: { id: string; add: boolean }) => (add ? api.put(`/collections/${id}/monitors/${monitor.id}`) : api.delete(`/collections/${id}/monitors/${monitor.id}`)),
    onSuccess: refresh, onError: toastError,
  });
  if (!collections.data?.length) return null;
  return (
    <div className="mb-6 flex flex-wrap items-center gap-2 text-sm">
      <span className="text-muted">Collections:</span>
      {collections.data.map((c) => {
        const member = monitor.collectionIds.includes(c.id);
        return (
          <button key={c.id} type="button" aria-pressed={member} disabled={toggle.isPending} onClick={() => toggle.mutate({ id: c.id, add: !member })}
            className={`rounded-full border px-3 py-1 ${member ? 'border-brand bg-tint text-brand' : 'border-line text-muted hover:text-ink'}`}>{c.name}</button>
        );
      })}
    </div>
  );
}

function Timeline({ monitor, version }: { monitor: Monitor; version: string }) {
  const [page, setPage] = useState(0);
  const changes = useQuery({ queryKey: ['changes', monitor.id, page, version], queryFn: () => api.get<Page<ChangeItem>>(`/changes?monitor=${monitor.id}&page=${page}`) });
  return (
    <div className="space-y-8">
    {page === 0 && Boolean(changes.data?.items.length) && <ChangeCore changes={changes.data?.items ?? []} showMonitor={false} />}
    <Card>
      <QueryView query={changes}>
        {(result) => result.items.length ? (
          <>
            <ol className="settle divide-y divide-line">{result.items.map((c) => <ChangeRow key={c.id} change={c} showMonitor={false} />)}</ol>
            <Pagination page={result.page} size={result.size} total={result.total} onPage={setPage} />
          </>
        ) : <Empty title={monitor.snapshotCount ? 'No changes yet' : 'Waiting for the first check'}>{monitor.snapshotCount ? 'The first version is stored. Any difference from it will appear here.' : 'The first version will be stored in a moment.'}</Empty>}
      </QueryView>
      <p className="border-t border-line px-5 py-3 text-xs text-muted">History begins when Ichnion first saw this page on {dateTime(monitor.createdAt)}. It says nothing about what the page contained before that.</p>
    </Card>
    </div>
  );
}

function Snapshots({ monitor, version }: { monitor: Monitor; version: string }) {
  const snapshots = useQuery({ queryKey: ['snapshots', monitor.id, version], queryFn: () => api.get<Snapshot[]>(`/monitors/${monitor.id}/snapshots`) });
  return (
    <QueryView query={snapshots}>
      {(list) => (
        <div className="space-y-6">
          {monitor.kind === 'JOB' && list[0] && <Card title="Read from the latest version"><JobFieldsTable fields={list[0].jobFields} /></Card>}
          <Card title="Stored versions" action={list.length > 1 && <ButtonLink variant="secondary" to={`/app/monitors/${monitor.id}/compare`}><GitCompareArrows className="size-4" aria-hidden />Compare versions</ButtonLink>}>
            {list.length === 0 ? <Empty title="Nothing stored yet">The first successful check stores a version.</Empty> : (
              <ul className="settle divide-y divide-line text-sm">
                {list.map((s, i) => (
                  <li key={s.id} className="flex flex-wrap items-center gap-x-6 gap-y-1 px-5 py-3.5">
                    <div className="min-w-0 flex-1 basis-72">
                      <p className="font-medium">{dateTime(s.capturedAt)} {i === 0 && <Badge tone="brand">Latest</Badge>}</p>
                      <p className="text-muted">Unchanged until {dateTime(s.lastSeenAt)}. {s.lineCount} lines, {bytes(s.byteSize)}{s.truncated && ', shortened because the page is very long'}</p>
                      <p className="truncate font-mono text-xs text-muted" title="SHA-256 of the normalised text">{s.contentHash}</p>
                    </div>
                    <a href={`/api/snapshots/${s.id}/source`} className="font-medium text-brand hover:underline">Download source</a>
                    {list[i + 1] && <Link viewTransition to={`/app/monitors/${monitor.id}/compare?from=${list[i + 1]?.id}&to=${s.id}`} className="font-medium text-brand hover:underline">Compare with previous</Link>}
                  </li>
                ))}
              </ul>
            )}
          </Card>
        </div>
      )}
    </QueryView>
  );
}

const OUTCOME = { BASELINE: 'First version stored', UNCHANGED: 'No change', CHANGED: 'Change found' };

function Checks({ id, version }: { id: string; version: string }) {
  const jobs = useQuery({ queryKey: ['jobs', id, version], queryFn: () => api.get<Job[]>(`/monitors/${id}/jobs`) });
  return (
    <Card title="Last 50 checks">
      <QueryView query={jobs}>
        {(list) => (
          <ul className="settle divide-y divide-line text-sm">
            {list.map((j) => (
              <li key={j.id} className="flex flex-wrap items-baseline gap-x-4 gap-y-1 px-5 py-3">
                <span className="w-48 text-muted">{dateTime(j.createdAt)}</span>
                <span className="flex-1 basis-60 font-medium">{j.status === 'SUCCEEDED' && j.outcome ? OUTCOME[j.outcome]
                  : j.status === 'FAILED' ? <span className="text-del">Failed: {j.errorMessage}</span>
                    : j.status === 'RETRY' ? `Trying again: ${j.errorMessage}` : 'In progress'}</span>
                <span className="text-muted">{j.triggerType === 'MANUAL' ? 'Requested' : 'Scheduled'}{j.fetchMs !== null && `, ${j.fetchMs} ms`}{j.attempts > 1 && `, ${j.attempts} attempts`}</span>
              </li>
            ))}
          </ul>
        )}
      </QueryView>
    </Card>
  );
}
