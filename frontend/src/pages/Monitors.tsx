import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Radar } from 'lucide-react';
import { useSearchParams } from 'react-router';
import { MonitorTable } from '../components/MonitorTable';
import { ButtonLink, Card, Empty, CONTROL, PageHeader, Pagination, QueryView } from '../components/ui';
import { api, type Collection, type MonitorItem, type Page, query } from '../lib/api';
import { useConfig } from '../lib/state';

export default function Monitors() {
  const [params, setParams] = useSearchParams();
  const config = useConfig();
  const filters = { q: params.get('q') ?? '', status: params.get('status') ?? '', collection: params.get('collection') ?? '' };
  const page = Number(params.get('page') ?? 0);
  const monitors = useQuery({
    queryKey: ['monitors', filters, page], placeholderData: keepPreviousData, refetchInterval: 15_000,
    queryFn: () => api.get<Page<MonitorItem>>(`/monitors${query({ ...filters, page })}`),
  });
  const collections = useQuery({ queryKey: ['collections'], queryFn: () => api.get<Collection[]>('/collections') });
  const set = (key: string, value: string) => setParams((p) => {
    if (value) p.set(key, value); else p.delete(key);
    if (key !== 'page') p.delete('page');
    return p;
  }, { replace: true });
  const filtered = Object.values(filters).some(Boolean);

  return (
    <>
      <PageHeader title="Monitors" description={config.data && `You can watch up to ${config.data.monitorsPerUser} pages.`} actions={<ButtonLink to="/app/monitors/new">Add monitor</ButtonLink>} />
      <Card>
        <div className="flex flex-wrap gap-3 border-b border-line p-4">
          <input type="search" aria-label="Search monitors" placeholder="Search by name or address" defaultValue={filters.q} onChange={(e) => set('q', e.target.value)} className={`${CONTROL} flex-1 basis-56`} />
          <select aria-label="Status" value={filters.status} onChange={(e) => set('status', e.target.value)} className={CONTROL}>
            <option value="">Any status</option><option value="ACTIVE">Active</option><option value="PAUSED">Paused</option><option value="SUSPENDED">Suspended</option>
          </select>
          {Boolean(collections.data?.length) && (
            <select aria-label="Collection" value={filters.collection} onChange={(e) => set('collection', e.target.value)} className={`${CONTROL} max-w-52`}>
              <option value="">Any collection</option>{collections.data?.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          )}
        </div>
        <QueryView query={monitors}>
          {(result) => result.items.length ? (
            <>
              <MonitorTable items={result.items} />
              <Pagination page={result.page} size={result.size} total={result.total} onPage={(p) => set('page', p ? String(p) : '')} />
            </>
          ) : filtered
            ? <Empty title="No monitors match">Try a different search or clear the filters.</Empty>
            : <Empty icon={<Radar className="size-8" />} title="You are not watching anything yet" action={<ButtonLink to="/app/monitors/new">Add monitor</ButtonLink>}>Start with any public page.</Empty>}
        </QueryView>
      </Card>
    </>
  );
}
