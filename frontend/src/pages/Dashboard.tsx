import { useQuery } from '@tanstack/react-query';
import { Radar } from 'lucide-react';
import { type PointerEvent, useState } from 'react';
import { Link } from 'react-router';
import { ChangeCore } from '../components/ChangeCore';
import { CountChart, DailyChart } from '../components/Charts';
import { Count } from '../components/Count';
import { MonitorTable } from '../components/MonitorTable';
import { ButtonLink, Card, Empty, CONTROL, PageHeader, QueryView } from '../components/ui';
import { api, type ChangeItem, type Dashboard as Data, type MonitorItem, type Page } from '../lib/api';
import { CATEGORY_LABEL } from '../lib/format';
import { useProfile } from '../lib/state';

/** The slab leans towards the pointer. */
const lean = (event: PointerEvent<HTMLElement>) => {
  if (event.pointerType !== 'mouse') return;
  const { left, top, width, height } = event.currentTarget.getBoundingClientRect();
  event.currentTarget.style.setProperty('--lean-y', `${((event.clientX - left) / width - 0.5) * 22}deg`);
  event.currentTarget.style.setProperty('--lean-x', `${(0.5 - (event.clientY - top) / height) * 18}deg`);
};
const level = (event: PointerEvent<HTMLElement>) => {
  event.currentTarget.style.removeProperty('--lean-x');
  event.currentTarget.style.removeProperty('--lean-y');
};

function Stat({ label, value, note, color }: { label: string; value: number; note?: string; color: string }) {
  return (
    <div onPointerMove={lean} onPointerLeave={level} className="slab lean group relative overflow-hidden px-5 pt-6 pb-4">
      <span aria-hidden className="absolute inset-x-0 top-0 h-2 transition-[height] duration-300 ease-settle group-hover:h-4" style={{ background: color }} />
      <dt className="text-sm text-muted">{label}</dt>
      <dd className="mt-1 font-display text-5xl font-extrabold"><Count value={value} /></dd>
      <dd className="mt-1 min-h-4 text-xs text-muted">{note}</dd>
    </div>
  );
}

export default function Dashboard() {
  const me = useProfile();
  const [days, setDays] = useState(30);
  const dashboard = useQuery({ queryKey: ['dashboard', days], queryFn: () => api.get<Data>(`/dashboard?days=${days}`), refetchInterval: 60_000 });
  const recent = useQuery({ queryKey: ['changes', 'recent'], queryFn: () => api.get<Page<ChangeItem>>('/changes?size=9'), refetchInterval: 60_000 });
  const monitors = useQuery({ queryKey: ['monitors', 'top'], queryFn: () => api.get<Page<MonitorItem>>('/monitors?size=8'), refetchInterval: 60_000 });

  return (
    <>
      <PageHeader title="Dashboard" description={me.data ? `Welcome back, ${me.data.displayName}.` : undefined} actions={
        <>
          <label className="sr-only" htmlFor="window">Period</label>
          <select id="window" className={CONTROL} value={days} onChange={(e) => setDays(Number(e.target.value))}>
            {[7, 30, 90].map((d) => <option key={d} value={d}>Last {d} days</option>)}
          </select>
          <ButtonLink to="/app/monitors/new">Add monitor</ButtonLink>
        </>
      } />
      <QueryView query={dashboard}>
        {({ totals, daily, categories }) => {
          if (totals.totalMonitors === 0) {
            return (
              <Card>
                <Empty icon={<Radar className="size-8" />} title="Watch your first page" action={<ButtonLink to="/app/monitors/new">Add monitor</ButtonLink>}>
                  Add a public web page and Ichnion will keep a history of what it says.
                </Empty>
              </Card>
            );
          }
          const finished = totals.checksCompleted + totals.checksFailed;
          return (
            <div className="space-y-8">
              <dl className="settle grid grid-cols-2 gap-4 lg:grid-cols-4">
                <Stat color="#e0786f" label="Active monitors" value={totals.activeMonitors} note={`${totals.totalMonitors} in total`} />
                <Stat color="#a5325f" label="Changes detected" value={totals.changesDetected} />
                <Stat color="#5b9aa0" label="Checks completed" value={totals.checksCompleted} note={finished ? `${Math.floor((100 * totals.checksCompleted) / finished)}% succeeded` : 'None yet'} />
                <Stat color="#2e4a6e" label="Failed checks" value={totals.checksFailed} />
              </dl>
              <QueryView query={recent}>
                {(page) => page.items.length
                  ? <ChangeCore changes={page.items} />
                  : <Card><Empty title="No changes yet">Ichnion has a first version of your pages. Each change it finds will add a layer here.</Empty></Card>}
              </QueryView>
              <Card title="Monitors" action={<Link viewTransition to="/app/monitors" className="text-sm font-medium text-brand hover:underline">See all</Link>}>
                <QueryView query={monitors}>{(page) => <MonitorTable items={page.items} />}</QueryView>
              </Card>
              <div className="grid gap-6 lg:grid-cols-2">
                <DailyChart title="Changes over time" days={daily} series={[{ key: 'changes', label: 'Changes', color: 'var(--c-series-1)' }]} />
                <DailyChart title="Check results" days={daily} series={[
                  { key: 'succeeded', label: 'Succeeded', color: 'var(--c-series-1)' }, { key: 'failed', label: 'Failed', color: 'var(--c-series-2)' }]} />
                <CountChart title="Changes by category" rows={categories.map((c) => ({ label: CATEGORY_LABEL[c.category], count: c.count }))} />
                <DailyChart title="Notifications sent" days={daily} series={[
                  { key: 'notifications', label: 'In app', color: 'var(--c-series-1)' }, { key: 'emails', label: 'Email', color: 'var(--c-series-2)' }]} />
              </div>
            </div>
          );
        }}
      </QueryView>
    </>
  );
}

