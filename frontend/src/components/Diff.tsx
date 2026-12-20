import { Fragment, useMemo, useState } from 'react';
import type { Segment, Token } from '../lib/api';
import { foldRows } from '../lib/fold';
import { Button } from './ui';

/**
 * Everything here renders page content as text nodes, so markup in a monitored page is shown, never run.
 * Additions and removals carry a sign and an <ins>/<del> element as well as a colour.
 */
function Words({ text, tokens, side }: { text: string; tokens: Token[] | null; side: 'old' | 'new' }) {
  if (!tokens?.length) return <>{text}</>;
  const skip = side === 'old' ? 'INSERT' : 'DELETE';
  return (
    <>
      {tokens.filter((t) => t.op !== skip).map((t, i) => {
        if (t.op === 'EQUAL') return <Fragment key={i}>{t.text}</Fragment>;
        return side === 'old'
          ? <del key={i} className="eroded rounded-[3px] no-underline">{t.text}</del>
          : <ins key={i} className="deposited rounded-[3px] no-underline">{t.text}</ins>;
      })}
    </>
  );
}

function Cell({ row, side }: { row: Segment; side: 'old' | 'new' }) {
  const text = side === 'old' ? row.oldText : row.newText;
  const line = side === 'old' ? row.oldLine : row.newLine;
  const changed = row.type !== 'EQUAL' && text !== null;
  const tone = text === null ? 'bg-raised/60' : !changed ? '' : side === 'old' ? 'bg-del-bg' : 'bg-add-bg';
  return (
    <>
      <td className={`w-14 px-2 py-1.5 text-right align-top font-mono text-xs text-muted tabular-nums select-none ${tone}`}>
        {changed && <span className={side === 'old' ? 'text-del' : 'text-add'}>{side === 'old' ? '−' : '+'}</span>} {line}
      </td>
      <td className={`px-3 py-1.5 align-top [overflow-wrap:anywhere] ${tone}`}>
        {text !== null && <Words text={text} tokens={row.tokens} side={side} />}
      </td>
    </>
  );
}

const PAGE = 400;

export function SideBySide({ rows, oldLabel, newLabel }: { rows: Segment[]; oldLabel: string; newLabel: string }) {
  const [open, setOpen] = useState<ReadonlySet<number>>(new Set());
  const [limit, setLimit] = useState(PAGE);
  const blocks = useMemo(() => foldRows(rows, open), [rows, open]);
  return (
    <div>
      <div className="overflow-x-auto" role="region" aria-label="Side-by-side comparison" tabIndex={0}>
        <table className="w-full min-w-[30rem] table-fixed border-collapse text-sm">
          <colgroup><col className="w-14" /><col /><col className="w-14" /><col /></colgroup>
          <thead>
            <tr className="border-b border-line text-left text-xs text-muted">
              <th colSpan={2} scope="col" className="px-3 py-2 font-medium">{oldLabel}</th>
              <th colSpan={2} scope="col" className="border-l border-line px-3 py-2 font-medium">{newLabel}</th>
            </tr>
          </thead>
          <tbody>
            {blocks.slice(0, limit).map((b) => b.kind === 'gap' ? (
              <tr key={`gap-${b.id}`}>
                <td colSpan={4} className="border-y border-line bg-raised/50 p-0 text-center">
                  <button type="button" className="w-full px-3 py-1.5 text-xs text-muted hover:text-ink" onClick={() => setOpen(new Set(open).add(b.id))}>
                    Show {b.count} unchanged {b.count === 1 ? 'line' : 'lines'}
                  </button>
                </td>
              </tr>
            ) : (
              <tr key={`${b.row.oldLine ?? '-'}:${b.row.newLine ?? '-'}`}><Cell row={b.row} side="old" /><Cell row={b.row} side="new" /></tr>
            ))}
          </tbody>
        </table>
      </div>
      {blocks.length > limit && (
        <div className="p-3 text-center"><Button variant="secondary" onClick={() => setLimit(limit + PAGE)}>Show more rows</Button></div>
      )}
    </div>
  );
}

/** The headline change: previous value in red, current value in green. */
export function BeforeAfter({ oldValue, newValue, size = 'base' }: { oldValue: string | null; newValue: string | null; size?: 'base' | 'lg' }) {
  if (oldValue === null && newValue === null) return null;
  const large = size === 'lg';
  const pad = large ? 'px-5 py-4 text-2xl' : 'px-3.5 py-2.5 text-sm';
  return (
    <dl className="grid gap-2 sm:grid-cols-2">
      <div className={`min-w-0 rounded-[8px] bg-del-bg ${pad}`}>
        <dt className="text-xs font-medium text-del">Previous</dt>
        <dd className={`[overflow-wrap:anywhere] ${large ? 'font-display font-bold' : ''}`}>{oldValue === null ? <span className="text-muted">Not present</span> : <span className={large ? 'eroded' : ''}>{oldValue}</span>}</dd>
      </div>
      <div className={`min-w-0 rounded-[8px] bg-add-bg ${pad}`}>
        <dt className="text-xs font-medium text-add">Current</dt>
        <dd className={`[overflow-wrap:anywhere] ${large ? 'font-display font-bold' : ''}`}>{newValue === null ? <span className="text-muted">Not present</span> : <span className={large ? 'deposited' : ''}>{newValue}</span>}</dd>
      </div>
    </dl>
  );
}
