import { Link } from 'react-router';
import type { MonitorItem } from '../lib/api';
import { hostOf, relative } from '../lib/format';
import { StatusBadge } from './ui';

export function MonitorTable({ items }: { items: MonitorItem[] }) {
  return (
    <div className="overflow-x-auto" role="region" aria-label="Monitors" tabIndex={0}>
      <table className="w-full min-w-[46rem] text-left text-sm">
        <thead className="text-xs text-muted">
          <tr className="border-b border-line">
            {['Website', 'Status', 'Last checked', 'Next check', 'Latest change'].map((h) => <th key={h} scope="col" className="px-5 py-2.5 font-medium">{h}</th>)}
          </tr>
        </thead>
        <tbody className="settle divide-y divide-line">
          {items.map((m) => (
            <tr key={m.id} className="hover:bg-raised/50">
              <td className="max-w-64 px-5 py-3">
                <Link viewTransition to={`/app/monitors/${m.id}`} className="block truncate font-medium hover:underline">{m.name}</Link>
                <span className="block truncate text-muted">{hostOf(m.url)}</span>
              </td>
              <td className="px-5 py-3"><StatusBadge status={m.status} checking={m.checking} failing={Boolean(m.lastErrorCode)} /></td>
              <td className="px-5 py-3 whitespace-nowrap text-muted">{m.lastCheckedAt ? relative(m.lastCheckedAt) : 'Not yet'}</td>
              <td className="px-5 py-3 whitespace-nowrap text-muted">{m.status === 'ACTIVE' ? relative(m.nextCheckAt) : 'Stopped'}</td>
              <td className="max-w-64 px-5 py-3">
                {m.latestChangeId && m.latestChangeAt
                  ? <Link viewTransition to={`/app/changes/${m.latestChangeId}`} className="hover:underline">{m.latestChangeHeadline}<span className="block text-muted">{relative(m.latestChangeAt)}</span></Link>
                  : <span className="text-muted">None yet</span>}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
