import { type ReactNode, useState } from 'react';
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import type { Day } from '../lib/api';
import { shortDay } from '../lib/format';
import { Card, Empty } from './ui';

export interface Series { key: keyof Omit<Day, 'day'>; label: string; color: string }

const AXIS = { fontSize: 12, fill: 'var(--c-muted)' };
const TOOLTIP = {
  cursor: { fill: 'var(--c-raised)', opacity: 0.6 },
  contentStyle: { background: 'var(--c-surface)', border: '1px solid var(--c-line)', borderRadius: 8, fontSize: 13 },
  labelStyle: { color: 'var(--c-ink)', fontWeight: 600 },
  itemStyle: { color: 'var(--c-ink)' },
};

/** A chart with the same numbers available as a table. */
function ChartCard({ title, legend, table, empty, children }:
  { title: string; legend?: ReactNode; table: ReactNode; empty: boolean; children: ReactNode }) {
  const [asTable, setAsTable] = useState(false);
  return (
    <Card title={title} action={!empty && (
      <button type="button" className="text-xs font-medium text-muted underline hover:text-ink" onClick={() => setAsTable(!asTable)}>
        {asTable ? 'Show chart' : 'Show table'}
      </button>
    )}>
      {empty && <Empty title="Nothing to show yet">This fills in as your monitors run.</Empty>}
      {!empty && asTable && <div className="max-h-72 overflow-auto p-5 text-sm" role="region" aria-label={title} tabIndex={0}>{table}</div>}
      {!empty && !asTable && <div className="p-5">{legend}<div className="h-56">{children}</div></div>}
    </Card>
  );
}

export function DailyChart({ title, days, series }: { title: string; days: Day[]; series: Series[] }) {
  return (
    <ChartCard title={title} empty={days.every((d) => series.every((s) => d[s.key] === 0))}
      legend={series.length > 1 && (
        <ul className="mb-3 flex flex-wrap gap-4 text-xs text-muted">
          {series.map((s) => (
            <li key={s.key} className="flex items-center gap-1.5"><span className="size-2.5 rounded-sm" style={{ background: s.color }} />{s.label}</li>
          ))}
        </ul>
      )}
      table={
        <table className="w-full text-left tabular-nums">
          <thead className="text-muted">
            <tr><th scope="col" className="py-1 font-medium">Day</th>{series.map((s) => <th key={s.key} scope="col" className="py-1 text-right font-medium">{s.label}</th>)}</tr>
          </thead>
          <tbody>
            {days.map((d) => (
              <tr key={d.day} className="border-t border-line">
                <td className="py-1">{shortDay(d.day)}</td>{series.map((s) => <td key={s.key} className="py-1 text-right">{d[s.key]}</td>)}
              </tr>
            ))}
          </tbody>
        </table>
      }>
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={days} margin={{ top: 4, right: 4, bottom: 0, left: -18 }} barCategoryGap={2}>
          <CartesianGrid vertical={false} stroke="var(--c-line)" />
          <XAxis dataKey="day" tickFormatter={shortDay} tick={AXIS} tickLine={false} axisLine={{ stroke: 'var(--c-line)' }} minTickGap={32} />
          <YAxis allowDecimals={false} tick={AXIS} tickLine={false} axisLine={false} width={48} />
          <Tooltip {...TOOLTIP} labelFormatter={(d) => shortDay(String(d))} />
          {series.map((s) => (
            <Bar key={s.key} dataKey={s.key} name={s.label} stackId="all" fill={s.color} maxBarSize={24} isAnimationActive={false}
              stroke="var(--c-surface)" strokeWidth={series.length > 1 ? 1 : 0} radius={series.length > 1 ? 2 : [4, 4, 0, 0]} />
          ))}
        </BarChart>
      </ResponsiveContainer>
    </ChartCard>
  );
}

/** One hue: the labels carry identity and the length carries the count. */
export function CountChart({ title, rows }: { title: string; rows: { label: string; count: number }[] }) {
  return (
    <ChartCard title={title} empty={rows.length === 0}
      table={
        <table className="w-full tabular-nums">
          <tbody>
            {rows.map((r) => (
              <tr key={r.label} className="border-t border-line"><th scope="row" className="py-1 text-left font-normal">{r.label}</th><td className="py-1 text-right">{r.count}</td></tr>
            ))}
          </tbody>
        </table>
      }>
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={rows} layout="vertical" margin={{ top: 0, right: 32, bottom: 0, left: 8 }}>
          <XAxis type="number" hide allowDecimals={false} />
          <YAxis type="category" dataKey="label" tick={AXIS} tickLine={false} axisLine={false} width={84} />
          <Tooltip {...TOOLTIP} />
          <Bar dataKey="count" name="Changes" fill="var(--c-series-1)" maxBarSize={22} radius={[0, 4, 4, 0]} isAnimationActive={false}
            label={{ position: 'right', fill: 'var(--c-ink)', fontSize: 12 }} />
        </BarChart>
      </ResponsiveContainer>
    </ChartCard>
  );
}
