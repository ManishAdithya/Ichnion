import { useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import type { ChangeItem } from '../lib/api';
import { relative } from '../lib/format';
import { CATEGORY_STRATUM } from '../lib/strata';
import { CoreCanvas } from './CoreCanvas';
import { BeforeAfter } from './Diff';
import { CategoryBadge } from './ui';

const DEPTH = 9;

/**
 * A core sample of real history: one bed per change, newest on top, as thick as its relevance score and made of its
 * category's rock. The canvas repeats what the list beside it says, so nothing depends on seeing or pointing at it.
 */
export function ChangeCore({ changes, showMonitor = true }: { changes: ChangeItem[]; showMonitor?: boolean }) {
  const navigate = useNavigate();
  const shown = useMemo(() => changes.slice(0, DEPTH), [changes]);
  const [focus, setFocus] = useState(0);
  // Rock is listed from the oldest bed up. A lone change still gets bedrock to rest on.
  const layers = useMemo(() => [
    { color: '#8d8494', lithology: 'limestone' as const, thickness: 45 },
    ...[...shown].reverse().map((c) => ({ color: CATEGORY_STRATUM[c.category].color, lithology: CATEGORY_STRATUM[c.category].lithology, thickness: 22 + c.score })),
  ], [shown]);
  const toChange = (layer: number) => shown.length - layer;
  const current = shown[Math.min(focus, shown.length - 1)];
  if (!current) return null;

  return (
    <section aria-label="Core sample of recent changes" className="slab grid overflow-hidden lg:grid-cols-[1.15fr_1fr]">
      <div className="relative min-h-80 bg-raised/60 lg:min-h-[30rem]">
        <CoreCanvas interactive sway layers={layers} pose={{ distance: 8.5, pitch: 0.36, yaw: 0.6, gap: 0.06, offsetY: -0.03 }} className="absolute inset-0 h-full w-full"
          onHover={(layer) => { if (layer) setFocus(toChange(layer)); }}
          onSelect={(layer) => { const change = layer ? shown[toChange(layer)] : undefined; if (change) void navigate(`/app/changes/${change.id}`, { viewTransition: true }); }} />
        <p className="pointer-events-none absolute bottom-3 left-5 text-xs text-muted max-sm:hidden">Drag to turn. Point at a bed to read it.</p>
      </div>
      <div className="flex min-w-0 flex-col justify-between gap-6 p-6 sm:p-8">
        <div key={current.id} className="settle space-y-4">
          <p className="flex flex-wrap items-center gap-3 text-sm text-muted"><CategoryBadge category={current.category} />{relative(current.detectedAt)}</p>
          <h2 className="text-2xl leading-tight sm:text-3xl"><Link viewTransition to={`/app/changes/${current.id}`} className="hover:underline">{current.headline}</Link></h2>
          {showMonitor && <p className="truncate text-muted">{current.monitorName}</p>}
          <BeforeAfter oldValue={current.oldValue} newValue={current.newValue} />
        </div>
        <ol className="flex flex-col gap-0.5" aria-label="Beds, newest first">
          {shown.map((c, i) => (
            <li key={c.id}>
              <button type="button" onClick={() => setFocus(i)} onMouseEnter={() => setFocus(i)} aria-current={c === current}
                className="group flex w-full items-center gap-3 text-left text-sm">
                <span aria-hidden className="h-5 shrink-0 rounded-[3px] transition-[width] duration-500 ease-settle" style={{ width: `${c === current ? 45 : 14 + c.score * 0.2}%`, background: CATEGORY_STRATUM[c.category].color }} />
                <span className={`truncate ${c === current ? 'font-semibold' : 'text-muted group-hover:text-ink'}`}>{c.headline}</span>
              </button>
            </li>
          ))}
        </ol>
      </div>
    </section>
  );
}
