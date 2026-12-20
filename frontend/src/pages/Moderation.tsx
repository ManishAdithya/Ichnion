import { useMutation, useQuery } from '@tanstack/react-query';
import { Link } from 'react-router';
import { SideBySide } from '../components/Diff';
import { Button, Card, CategoryBadge, Empty, PageHeader, QueryView } from '../components/ui';
import { type AbuseReport, api, type PendingRecord } from '../lib/api';
import { dateTime } from '../lib/format';
import { toastError, useRefresh } from '../lib/state';

export default function Moderation() {
  const refresh = useRefresh();
  const pending = useQuery({ queryKey: ['admin', 'pending'], queryFn: () => api.get<PendingRecord[]>('/admin/records/pending') });
  const reports = useQuery({ queryKey: ['admin', 'reports'], queryFn: () => api.get<AbuseReport[]>('/admin/reports') });
  const act = useMutation({ mutationFn: ({ path, body }: { path: string; body: object }) => api.post(path, body), onSuccess: refresh, onError: toastError });
  const resolve = (id: string, resolution: 'DISMISS' | 'UPHOLD') => act.mutate({ path: `/admin/reports/${id}/resolve`, body: { resolution } });
  const review = (id: string, decision: 'APPROVE' | 'REJECT') => act.mutate({ path: `/admin/records/${id}/review`, body: { decision } });
  return (
    <>
      <PageHeader title="Moderation" description="Decide what appears in Explore." />
      <div className="space-y-6">
        <Card title="Reports">
          <QueryView query={reports}>
            {(list) => list.length ? (
              <ul className="divide-y divide-line text-sm">
                {list.map((r) => (
                  <li key={r.id} className="flex flex-wrap items-start gap-4 px-5 py-4">
                    <div className="min-w-0 flex-1 basis-72">
                      <Link to={`/explore/${r.slug}`} className="font-medium hover:underline">{r.title}</Link>
                      <p className="text-muted">{r.reason.replace('_', ' ').toLowerCase()}, {dateTime(r.createdAt)}</p>
                      {r.details && <p className="mt-1 whitespace-pre-line">{r.details}</p>}
                    </div>
                    <Button variant="secondary" onClick={() => resolve(r.id, 'DISMISS')}>Dismiss</Button>
                    <Button variant="danger" onClick={() => resolve(r.id, 'UPHOLD')}>Remove record</Button>
                  </li>
                ))}
              </ul>
            ) : <Empty title="No open reports" />}
          </QueryView>
        </Card>
        <QueryView query={pending}>
          {(list) => list.length === 0 ? <Card title="Waiting for review"><Empty title="Nothing to review" /></Card> : list.map((r) => (
            <Card key={r.id} title={r.title} action={
              <div className="flex gap-2">
                <Button variant="secondary" onClick={() => review(r.id, 'REJECT')}>Reject</Button>
                <Button onClick={() => review(r.id, 'APPROVE')}>Approve</Button>
              </div>
            }>
              <p className="flex flex-wrap gap-3 px-5 py-3 text-sm text-muted"><CategoryBadge category={r.category} /><span className="[overflow-wrap:anywhere]">{r.sourceUrl}</span></p>
              <SideBySide rows={r.segments} oldLabel="Previous" newLabel="Current" />
            </Card>
          ))}
        </QueryView>
      </div>
    </>
  );
}
