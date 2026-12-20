import { useReducedMotion } from 'motion/react';
import { useEffect, useRef } from 'react';
import { STRATA } from '../lib/strata';
import type { Layer, Pose, StrataCore } from '../three/StrataCore';
import { CoreCanvas } from './CoreCanvas';

/** Invented changes from several pages, oldest first, captioned as an example. Beds 3 and 4 carry the story the page tells. */
const HISTORY = [
  { date: '3 Nov', text: 'Exam timetable first stored', thickness: 1.1 },
  { date: '9 Nov', text: 'Headphones back in stock', thickness: 0.7 },
  { date: '21 Nov', text: 'Internship CGPA 7.5 to 7.0', thickness: 1.3 },
  { date: '2 Dec', text: 'Pro plan $20 a month', thickness: 0.8, engraving: ['Pro plan', '$20 a month'] },
  { date: '5 Dec', text: 'Pro plan $25 a month', thickness: 1, engraving: ['Pro plan', '$25 a month'] },
  { date: '11 Dec', text: 'Returns cut to 14 days', thickness: 0.75 },
  { date: '18 Dec', text: 'Exam moved to 19 May', thickness: 0.9 },
];

const LAYERS: Layer[] = [...STRATA].reverse().slice(1).map((s, i) => ({
  color: s.color, lithology: s.lithology, thickness: HISTORY[i]?.thickness ?? 1, engraving: HISTORY[i]?.engraving,
}));

/** One pose per chapter of the page. Scrolling blends from each to the next. */
const WIDE: Partial<Pose>[] = [
  { yaw: 0.62, pitch: 0.36, distance: 9.5, gap: 0, offsetX: 0.235, offsetY: -0.035, drawn: null, reach: 0 },
  { yaw: 1.0, pitch: 0.28, distance: 12.3, gap: 0.42, offsetX: -0.31, offsetY: -0.01, drawn: null, reach: 0 },
  { yaw: 0.2, pitch: 0.92, distance: 11.6, gap: 0.5, offsetX: 0.24, offsetY: -0.18, drawn: 3, reach: 2.75 },
  { yaw: -0.16, pitch: 0.96, distance: 11.4, gap: 0.5, offsetX: 0.24, offsetY: -0.16, drawn: 4, reach: 2.75 },
  { yaw: -0.75, pitch: 0.3, distance: 9, gap: 0, offsetX: -0.25, offsetY: -0.01, drawn: null, reach: 0 },
];
const NARROW: Partial<Pose>[] = WIDE.map((p, i) => ({
  ...p, offsetX: 0, offsetY: [-0.27, -0.21, -0.29, -0.3, -0.24][i] ?? 0, distance: [7.7, 10.2, 9.3, 9.3, 8][i],
}));

const mix = (a = 0, b = 0, t: number) => a + (b - a) * t;

/** Keeps the rock behind the chapters and turns it as they scroll past. */
export function LandingRock({ chapters }: { chapters: React.RefObject<HTMLElement | null> }) {
  const core = useRef<StrataCore | null>(null);
  const labels = useRef<HTMLDivElement>(null);
  const still = useReducedMotion() ?? false;
  const sync = useRef<() => void>(() => undefined);

  useEffect(() => {
    const follow = () => {
      const host = chapters.current;
      if (!core.current || !host) return;
      const poses = innerWidth < 1024 ? NARROW : WIDE;
      const progress = Math.max(0, Math.min(poses.length - 1, -host.getBoundingClientRect().top / innerHeight));
      const from = Math.min(poses.length - 2, Math.floor(progress));
      const raw = progress - from;
      // Hold each pose while its chapter is being read, and move between them.
      const t = still ? Number(raw > 0.5) : Math.max(0, Math.min(1, (raw - 0.25) / 0.5));
      const eased = t * t * (3 - 2 * t);
      const a = poses[from] as Partial<Pose>;
      const b = poses[from + 1] as Partial<Pose>;
      const near = eased < 0.5 ? a : b;
      core.current.setPose({
        yaw: mix(a.yaw, b.yaw, eased), pitch: mix(a.pitch, b.pitch, eased), distance: mix(a.distance, b.distance, eased),
        gap: mix(a.gap, b.gap, eased), offsetX: mix(a.offsetX, b.offsetX, eased), offsetY: mix(a.offsetY, b.offsetY, eased),
        drawn: near.drawn ?? null, reach: near.reach ?? 0,
      });
      // The captions belong to the second chapter, where the beds are apart.
      labels.current?.toggleAttribute('data-shown', progress > 0.7 && progress < 1.4);
    };
    sync.current = follow;
    follow();
    window.addEventListener('scroll', follow, { passive: true });
    window.addEventListener('resize', follow);
    return () => {
      window.removeEventListener('scroll', follow);
      window.removeEventListener('resize', follow);
    };
  }, [chapters, still]);

  const place = () => {
    const host = labels.current;
    if (!host?.hasAttribute('data-shown')) return;
    Array.from(host.children).forEach((label, i) => {
      const at = core.current?.anchor(i);
      if (at) (label as HTMLElement).style.transform = `translate(${at.x.toFixed(1)}px, ${at.y.toFixed(1)}px)`;
    });
  };

  return (
    <>
      <CoreCanvas layers={LAYERS} sway pose={innerWidth < 1024 ? NARROW[0] : WIDE[0]} className="relative h-full w-full"
        onReady={(instance) => {
          core.current = instance;
          if (instance) instance.onFrame = place;
          sync.current();
        }} />
      <div ref={labels} aria-hidden className="bed-labels absolute inset-0 max-lg:hidden">
        {HISTORY.map((bed, i) => (
          <div key={bed.date} className="absolute top-0 left-0">
            <p className="flex -translate-y-1/2 items-center gap-3 whitespace-nowrap" style={{ '--i': HISTORY.length - i } as React.CSSProperties}>
              <span className="h-px w-12 bg-muted" />
              <span className="w-12 text-sm text-muted tabular-nums">{bed.date}</span>
              <span className={bed.engraving ? 'font-bold' : 'font-medium'}>{bed.text}</span>
            </p>
          </div>
        ))}
      </div>
    </>
  );
}
