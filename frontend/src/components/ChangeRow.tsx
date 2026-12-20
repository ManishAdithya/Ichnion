import { Link, useViewTransitionState } from 'react-router';
import type { ChangeItem } from '../lib/api';
import { dateTime, hostOf, relative } from '../lib/format';
import { CATEGORY_STRATUM } from '../lib/strata';
import { BeforeAfter } from './Diff';
import { LithologyPattern } from './Rock';
import { Badge, CategoryBadge } from './ui';

/** One entry in a change list. The bed of rock at its edge widens with the relevance score. */
export function ChangeRow({ change, showMonitor = true }: { change: ChangeItem; showMonitor?: boolean }) {
  const { color, lithology } = CATEGORY_STRATUM[change.category];
  // While this change is opening or closing, its values travel between the list and the page.
  const travelling = useViewTransitionState(`/app/changes/${change.id}`);
  return (
    <li className="group relative flex transition-colors hover:bg-raised/50">
      <span aria-hidden className="relative shrink-0 overflow-hidden transition-[width] duration-500 ease-settle group-hover:w-10!"
        style={{ background: color, width: 6 + change.score * 0.16 }}><LithologyPattern kind={lithology} className="text-black" /></span>
      <div className="min-w-0 flex-1 px-5 py-5">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1.5">
          <CategoryBadge category={change.category} />
          <Link viewTransition to={`/app/changes/${change.id}`} className="text-lg font-semibold hover:underline">{change.headline}</Link>
          {change.repeated && <Badge>Seen before</Badge>}
          {!change.significant && <Badge>Minor</Badge>}
          <time dateTime={change.detectedAt} title={dateTime(change.detectedAt)} className="ml-auto text-sm text-muted">{relative(change.detectedAt)}</time>
        </div>
        {showMonitor && (
          <p className="mt-1 truncate text-sm text-muted">
            <Link viewTransition to={`/app/monitors/${change.monitorId}`} className="hover:underline">{change.monitorName}</Link> on {hostOf(change.url)}
          </p>
        )}
        <div className="mt-3 max-w-3xl" style={travelling ? { viewTransitionName: 'trace' } : undefined}><BeforeAfter oldValue={change.oldValue} newValue={change.newValue} /></div>
      </div>
    </li>
  );
}
