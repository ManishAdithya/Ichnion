import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { ChangeFilters, useChangeFilters } from '../components/ChangeFilters';
import { ChangeRow } from '../components/ChangeRow';
import { Card, Empty, PageHeader, Pagination, QueryView } from '../components/ui';
import { api, type ChangeItem, type Page, query } from '../lib/api';

export default function Changes() {
  const state = useChangeFilters();
  const changes = useQuery({
    queryKey: ['changes', state.request], placeholderData: keepPreviousData, refetchInterval: 60_000,
    queryFn: () => api.get<Page<ChangeItem>>(`/changes${query(state.request)}`),
  });
  return (
    <>
      <PageHeader title="Changes" description="Everything Ichnion has seen change, newest first." />
      <Card>
        <ChangeFilters state={state} withMajor />
        <QueryView query={changes}>
          {(result) => result.items.length ? (
            <>
              <ol className="settle divide-y divide-line">{result.items.map((c) => <ChangeRow key={c.id} change={c} />)}</ol>
              <Pagination page={result.page} size={result.size} total={result.total} onPage={(p) => state.set('page', p ? String(p) : '')} />
            </>
          ) : state.active ? <Empty title="No changes match">Try a wider date range or fewer filters.</Empty>
            : <Empty title="No changes yet">When a page you watch changes, it will appear here.</Empty>}
        </QueryView>
      </Card>
    </>
  );
}
