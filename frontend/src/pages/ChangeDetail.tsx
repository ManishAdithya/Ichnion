import { useMutation, useQuery } from '@tanstack/react-query';
import { Copy, Share2 } from 'lucide-react';
import { type FormEvent, useState } from 'react';
import { Link, useParams } from 'react-router';
import { Count } from '../components/Count';
import { BeforeAfter, SideBySide } from '../components/Diff';
import { Badge, Button, ButtonLink, Card, CategoryBadge, Checkbox, Dialog, ErrorNote, PageHeader, QueryView, TextField } from '../components/ui';
import { api, type ChangeDetail as Change, type Observation, type Share } from '../lib/api';
import { dateTime, hostOf, safeHref } from '../lib/format';
import { toast, toastError, useRefresh } from '../lib/state';

export default function ChangeDetail() {
  const { id = '' } = useParams();
  const [sharing, setSharing] = useState(false);
  const change = useQuery({ queryKey: ['change', id], queryFn: () => api.get<Change>(`/changes/${id}`) });
  const share = useQuery({ queryKey: ['share', id], queryFn: async () => (await api.get<Share | undefined>(`/changes/${id}/share`)) ?? null });
  return (
    <QueryView query={change}>
      {(c) => {
        const read = c.observations.filter((o) => o.oldValue !== null || o.newValue !== null);
        return (
          <>
            <PageHeader title={c.headline} description={
              <span className="flex flex-wrap items-center gap-x-3 gap-y-1">
                <CategoryBadge category={c.category} />{c.repeated && <Badge>Seen before</Badge>}{!c.significant && <Badge>Minor</Badge>}
                <span><Link viewTransition to={`/app/monitors/${c.monitorId}`} className="font-medium hover:underline">{c.monitorName}</Link>, detected {dateTime(c.detectedAt)}</span>
              </span>
            } actions={
              <>
                <Button variant="secondary" onClick={() => setSharing(true)} disabled={share.isPending}><Share2 className="size-4" aria-hidden />{share.data ? 'Sharing' : 'Share'}</Button>
                {c.previousSnapshotId && <ButtonLink to={`/app/monitors/${c.monitorId}/compare?from=${c.previousSnapshotId}&to=${c.snapshotId}`}>Compare full pages</ButtonLink>}
              </>
            } />
            <div className="space-y-6">
              <div style={{ viewTransitionName: 'trace' }}><BeforeAfter oldValue={c.oldValue} newValue={c.newValue} size="lg" /></div>
              <Card title="What the page said">
                <SideBySide rows={c.segments} oldLabel={`Last seen ${dateTime(c.previousSeenAt)}`} newLabel={`Seen ${dateTime(c.detectedAt)}`} />
              </Card>
              <div className="grid items-start gap-6 lg:grid-cols-2">
                <Card title="What Ichnion recognised">
                  {read.length ? <ul className="divide-y divide-line">{read.map((o, i) => <ObservationItem key={i} observation={o} />)}</ul>
                    : <p className="px-5 py-4 text-sm text-muted">No specific value could be read with certainty, so nothing is claimed beyond the text above.</p>}
                  <p className="border-t border-line px-5 py-3 text-xs text-muted">Found by fixed text rules, not by AI. The page text above is the evidence.</p>
                </Card>
                <div className="space-y-6"><Score change={c} /><Evidence change={c} /></div>
              </div>
            </div>
            <Dialog title="Share this change" open={sharing} onClose={() => setSharing(false)}>
              <ShareForm change={c} share={share.data ?? null} />
            </Dialog>
          </>
        );
      }}
    </QueryView>
  );
}

const ObservationItem = ({ observation: o }: { observation: Observation }) => (
  <li className="space-y-2 px-5 py-4 text-sm">
    <p className="font-medium">{o.label}</p>
    <BeforeAfter oldValue={o.oldValue} newValue={o.newValue} />
    <details className="text-muted">
      <summary className="cursor-pointer">Source lines</summary>
      {o.oldSource && <p className="mt-1 [overflow-wrap:anywhere]">Before: “{o.oldSource}”</p>}
      {o.newSource && <p className="mt-1 [overflow-wrap:anywhere]">After: “{o.newSource}”</p>}
      <p className="mt-1 font-mono text-xs">Rule: {o.rule}</p>
    </details>
  </li>
);

function Score({ change }: { change: Change }) {
  const r = change.relevance;
  const parts = [
    ['Category', r.categoryPoints],
    [r.matchedKeywords.length ? `Keywords: ${r.matchedKeywords.join(', ')}` : 'Keywords', r.keywordPoints],
    ['How much changed', r.magnitudePoints],
    ['Your preferences', r.preferencePoints],
  ] as const;
  return (
    <Card title="Relevance score" action={<span className="font-display text-3xl font-extrabold"><Count value={change.score} /><span className="text-sm font-normal text-muted"> of 100</span></span>}>
      <dl className="space-y-1.5 px-5 py-4 text-sm">
        {parts.map(([label, points]) => <div key={label} className="flex justify-between gap-4"><dt className="text-muted">{label}</dt><dd className="tabular-nums">+{points}</dd></div>)}
      </dl>
      <p className="border-t border-line px-5 py-3 text-xs text-muted">A ranking built from simple rules. It is not a probability or a measure of confidence.</p>
    </Card>
  );
}

function Evidence({ change: c }: { change: Change }) {
  const structure = Object.entries(c.structureDelta);
  return (
    <Card title="Evidence">
      <dl className="space-y-3 px-5 py-4 text-sm">
        <div><dt className="text-muted">Source</dt><dd className="[overflow-wrap:anywhere]"><a href={safeHref(c.url)} target="_blank" rel="noreferrer noopener" className="hover:underline">{c.url}</a></dd></div>
        <div><dt className="text-muted">Content hash before</dt><dd className="font-mono text-xs break-all">{c.previousHash}</dd></div>
        <div><dt className="text-muted">Content hash after</dt><dd className="font-mono text-xs break-all">{c.currentHash}</dd></div>
        <div><dt className="text-muted">Snapshot</dt><dd className="font-mono text-xs break-all">{c.snapshotId}</dd></div>
        {structure.length > 0 && <div><dt className="text-muted">Page structure</dt><dd className="font-mono text-xs">{structure.map(([tag, n]) => `${n > 0 ? '+' : '−'}${Math.abs(n)} <${tag}>`).join('  ')}</dd></div>}
      </dl>
      <p className="flex flex-wrap gap-4 border-t border-line px-5 py-3 text-sm">
        {c.previousSnapshotId && <a href={`/api/snapshots/${c.previousSnapshotId}/source`} className="font-medium text-brand hover:underline">Source before</a>}
        <a href={`/api/snapshots/${c.snapshotId}/source`} className="font-medium text-brand hover:underline">Source after</a>
      </p>
    </Card>
  );
}

const SHARE_STATUS: Record<Share['status'], string> = {
  UNLISTED: 'Anyone with the link can see it.', PENDING: 'Anyone with the link can see it. A moderator will decide whether to list it in Explore.',
  LISTED: 'Listed in Explore.', REJECTED: 'Not accepted for Explore. The link still works.', REMOVED: 'Removed by a moderator.',
};

function ShareForm({ change, share }: { change: Change; share: Share | null }) {
  const refresh = useRefresh();
  const [title, setTitle] = useState(share?.title ?? '');
  const [list, setList] = useState(share ? ['PENDING', 'LISTED'].includes(share.status) : false);
  const save = useMutation({
    mutationFn: () => api.put(`/changes/${change.id}/share`, { title, listInExplorer: list }),
    onSuccess: async () => { await refresh(); toast(list ? 'Shared, and sent for review' : 'Link created'); },
  });
  const stop = useMutation({ mutationFn: () => api.delete(`/changes/${change.id}/share`), onSuccess: async () => { await refresh(); toast('No longer shared'); }, onError: toastError });
  const link = share && `${window.location.origin}/explore/${share.slug}`;
  const copy = () => void navigator.clipboard.writeText(link ?? '').then(() => toast('Link copied'), toastError);
  if (share?.status === 'REMOVED') return <p className="text-sm">{SHARE_STATUS.REMOVED} {share.reviewNote}</p>;
  return (
    <form className="space-y-4 text-sm" onSubmit={(e: FormEvent) => { e.preventDefault(); save.mutate(); }}>
      {share && link && (
        <div className="space-y-2 rounded-lg bg-raised p-3">
          <div className="flex items-center gap-2"><code className="min-w-0 flex-1 truncate font-mono text-xs">{link}</code><Button variant="secondary" onClick={copy}><Copy className="size-4" aria-hidden />Copy</Button></div>
          <p className="text-muted">{SHARE_STATUS[share.status]}</p>
        </div>
      )}
      <p className="text-muted">This publishes the changed text, the dates and the page address (<span className="[overflow-wrap:anywhere]">{change.url}</span>). Your name, the monitor’s name and your keywords are not included. Do not share a page whose address contains a private token.</p>
      {save.error && <ErrorNote error={save.error} />}
      <TextField label="Public title" required maxLength={160} placeholder={`Deadline moved at ${hostOf(change.url)}`} value={title} onChange={(e) => setTitle(e.target.value)} />
      <Checkbox label="Also ask to list it in Explore" hint="A moderator checks it first." checked={list} onChange={(e) => setList(e.target.checked)} />
      <div className="flex justify-end gap-2">
        {share && <Button variant="danger" busy={stop.isPending} onClick={() => stop.mutate()}>Stop sharing</Button>}
        <Button type="submit" busy={save.isPending}>{share ? 'Save' : 'Create link'}</Button>
      </div>
    </form>
  );
}
