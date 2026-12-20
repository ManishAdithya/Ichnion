import { keepPreviousData, useMutation, useQuery } from '@tanstack/react-query';
import { Bell } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router';
import { Badge, Button, Card, Empty, PageHeader, Pagination, QueryView, Tabs } from '../components/ui';
import { api, type Notification, type Page, query } from '../lib/api';
import { dateTime, relative } from '../lib/format';
import { toastError, useRefresh } from '../lib/state';

const VIEWS = [{ key: 'all', label: 'All' }, { key: 'unread', label: 'Unread' }, { key: 'important', label: 'Important' }] as const;
const EMAIL = { PENDING: 'Email on its way', SENDING: 'Email on its way', SENT: 'Emailed', FAILED: 'Email failed', UNKNOWN: 'Email not confirmed' };

export default function Notifications() {
  const [view, setView] = useState<(typeof VIEWS)[number]['key']>('all');
  const [page, setPage] = useState(0);
  const refresh = useRefresh();
  const list = useQuery({
    queryKey: ['notifications', view, page], placeholderData: keepPreviousData, refetchInterval: 30_000,
    queryFn: () => api.get<Page<Notification>>(`/notifications${query({ unread: view === 'unread', important: view === 'important', page })}`),
  });
  const mark = useMutation({ mutationFn: (path: string) => api.post(`/notifications/${path}`), onSuccess: refresh, onError: toastError });
  return (
    <>
      <PageHeader title="Notifications" actions={<Button variant="secondary" busy={mark.isPending && mark.variables === 'read-all'} onClick={() => mark.mutate('read-all')}>Mark all as read</Button>} />
      <Card>
        <div className="border-b border-line p-4"><Tabs items={VIEWS} value={view} onChange={(v) => { setView(v); setPage(0); }} label="Filter" /></div>
        <QueryView query={list}>
          {(result) => result.items.length ? (
            <>
              <ul className="settle divide-y divide-line">
                {result.items.map((n) => (
                  <li key={n.id} className="flex gap-3 px-5 py-4">
                    <span className={`mt-1 w-1.5 shrink-0 self-stretch rounded-full transition-colors duration-500 ${n.readAt ? 'bg-line' : 'bg-brand'}`}><span className="sr-only">{n.readAt ? '' : 'Unread'}</span></span>
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
                        <Link viewTransition to={n.changeId ? `/app/changes/${n.changeId}` : `/app/monitors/${n.monitorId}`} onClick={() => { if (!n.readAt) mark.mutate(`${n.id}/read`); }}
                          className={`hover:underline ${n.readAt ? '' : 'font-semibold'}`}>{n.title}</Link>
                        {n.important && <Badge tone="warn">Important</Badge>}
                        <time dateTime={n.createdAt} title={dateTime(n.createdAt)} className="ml-auto text-sm text-muted">{relative(n.createdAt)}</time>
                      </div>
                      <p className="mt-1 line-clamp-3 text-sm whitespace-pre-line text-muted">{n.body}</p>
                      <p className="mt-1.5 flex gap-4 text-xs text-muted">
                        <button type="button" className="font-medium underline hover:text-ink" onClick={() => mark.mutate(`${n.id}/${n.readAt ? 'unread' : 'read'}`)}>Mark as {n.readAt ? 'unread' : 'read'}</button>
                        {n.emailStatus && <span>{EMAIL[n.emailStatus]}</span>}
                      </p>
                    </div>
                  </li>
                ))}
              </ul>
              <Pagination page={result.page} size={result.size} total={result.total} onPage={setPage} />
            </>
          ) : <Empty icon={<Bell className="size-7" />} title={view === 'all' ? 'No notifications yet' : 'Nothing here'}>{view === 'all' ? 'You will hear about it when a page you watch changes.' : 'You are up to date.'}</Empty>}
        </QueryView>
      </Card>
    </>
  );
}
