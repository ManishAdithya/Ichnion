import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Link, useParams, useSearchParams } from 'react-router';
import { SideBySide } from '../components/Diff';
import { Card, Empty, PageHeader, QueryView, SelectField } from '../components/ui';
import { api, type Comparison, type Monitor, type Snapshot } from '../lib/api';
import { dateTime } from '../lib/format';

export default function Compare() {
  const { id = '' } = useParams();
  const [params, setParams] = useSearchParams();
  const monitor = useQuery({ queryKey: ['monitor', id], queryFn: () => api.get<Monitor>(`/monitors/${id}`) });
  const snapshots = useQuery({ queryKey: ['snapshots', id], queryFn: () => api.get<Snapshot[]>(`/monitors/${id}/snapshots`) });
  const to = params.get('to') ?? snapshots.data?.[0]?.id ?? '';
  const from = params.get('from') ?? snapshots.data?.[1]?.id ?? '';
  const comparison = useQuery({
    queryKey: ['compare', from, to], enabled: Boolean(from && to), staleTime: Infinity, placeholderData: keepPreviousData,
    queryFn: () => api.get<Comparison>(`/compare?from=${from}&to=${to}`),
  });
  const pick = (side: 'from' | 'to', value: string) => setParams({ from, to, [side]: value }, { replace: true });

  return (
    <>
      <PageHeader title="Compare versions" description={monitor.data && <Link to={`/app/monitors/${id}`} className="hover:underline">{monitor.data.name}</Link>} />
      <QueryView query={snapshots}>
        {(list) => list.length < 2
          ? <Card><Empty title="There is only one version so far">You can compare once the page has changed.</Empty></Card>
          : (
            <div className="space-y-6">
              <div className="grid gap-4 sm:grid-cols-2">
                {(['from', 'to'] as const).map((side) => (
                  <SelectField key={side} label={side === 'from' ? 'Earlier version' : 'Later version'} value={side === 'from' ? from : to} onChange={(e) => pick(side, e.target.value)}>
                    {list.map((s) => <option key={s.id} value={s.id}>{dateTime(s.capturedAt)} ({s.contentHash.slice(0, 8)})</option>)}
                  </SelectField>
                ))}
              </div>
              <QueryView query={comparison}>
                {(c) => (
                  <Card>
                    {!c.sameSettings && <p className="border-b border-line bg-warn-bg px-5 py-2.5 text-sm text-warn">These versions were read with different settings, such as another selector. Some differences may come from that and not from the page.</p>}
                    {c.rows.every((r) => r.type === 'EQUAL')
                      ? <Empty title="These versions have the same text">Their content hashes {c.from.contentHash === c.to.contentHash ? 'match' : 'differ'}.</Empty>
                      : <SideBySide key={`${from}-${to}`} rows={c.rows} oldLabel={dateTime(c.from.capturedAt)} newLabel={dateTime(c.to.capturedAt)} />}
                  </Card>
                )}
              </QueryView>
            </div>
          )}
      </QueryView>
    </>
  );
}
