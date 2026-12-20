import type { Lithology } from '../lib/strata';

/** Pattern artwork for one kind of rock, drawn in the current text colour over whatever is behind it. */
export function LithologyPattern({ kind, className = '' }: { kind: Lithology; className?: string }) {
  return <span aria-hidden className={`lithology lithology-${kind} ${className}`} />;
}

/** A small sample of rock: colour and pattern together. */
export function Swatch({ color, lithology, className = 'size-4' }: { color: string; lithology: Lithology; className?: string }) {
  return (
    <span aria-hidden className={`relative inline-block shrink-0 overflow-hidden rounded-[3px] ${className}`} style={{ background: color }}>
      <LithologyPattern kind={lithology} className="text-black" />
    </span>
  );
}

/** Folded beds drawn flat. Stands in for the 3D rock where WebGL is missing, and decorates empty states. */
export function FlatStrata({ colors, className = '' }: { colors: readonly string[]; className?: string }) {
  const band = 100 / (colors.length + 0.6);
  const edge = (y: number) => `C 70 ${y - 7}, 130 ${y + 8}, 200 ${y + 1} S 330 ${y - 8}, 400 ${y + 3}`;
  return (
    <svg viewBox="0 0 400 110" preserveAspectRatio="none" aria-hidden className={className}>
      {colors.map((color, i) => <path key={color} d={`M 0 ${8 + i * band} ${edge(8 + i * band)} V 110 H 0 Z`} fill={color} />)}
    </svg>
  );
}
