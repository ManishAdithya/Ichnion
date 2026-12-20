import type { Segment } from './api';

const CONTEXT = 2;

export type Block = { kind: 'row'; row: Segment } | { kind: 'gap'; id: number; count: number };

/** Folds long unchanged stretches, keeping a little context around each change. */
export function foldRows(rows: Segment[], open: ReadonlySet<number>): Block[] {
  const keep = new Array<boolean>(rows.length).fill(false);
  rows.forEach((row, i) => {
    if (row.type !== 'EQUAL') keep.fill(true, Math.max(0, i - CONTEXT), i + CONTEXT + 1);
  });
  const blocks: Block[] = [];
  let i = 0;
  while (i < rows.length) {
    let end = i + 1;
    if (!keep[i]) while (end < rows.length && !keep[end]) end++;
    if (keep[i] || open.has(i)) rows.slice(i, end).forEach((row) => blocks.push({ kind: 'row', row }));
    else blocks.push({ kind: 'gap', id: i, count: end - i });
    i = end;
  }
  return blocks;
}
