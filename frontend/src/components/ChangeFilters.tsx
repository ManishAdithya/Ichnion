import { useSearchParams } from 'react-router';
import { CATEGORIES, CATEGORY_LABEL } from '../lib/format';
import { CONTROL } from './ui';

/** Filter state lives in the address bar, so a filtered view can be bookmarked or shared. */
export function useChangeFilters() {
  const [params, setParams] = useSearchParams();
  const read = (key: string) => params.get(key) ?? '';
  const filters = { q: read('q'), category: read('category'), from: read('from'), to: read('to'), significantOnly: read('major') === '1' };
  const set = (key: string, value: string) => setParams((p) => {
    if (value) p.set(key, value); else p.delete(key);
    if (key !== 'page') p.delete('page');
    return p;
  }, { replace: true });
  // The "to" date is inclusive for people and exclusive for the API.
  const dayAfter = (day: string) => new Date(new Date(`${day}T00:00:00`).getTime() + 86_400_000).toISOString();
  return {
    filters, set, page: Number(params.get('page') ?? 0),
    active: Boolean(filters.q || filters.category || filters.from || filters.to || filters.significantOnly),
    request: {
      q: filters.q, category: filters.category, significantOnly: filters.significantOnly, page: Number(params.get('page') ?? 0),
      from: filters.from && new Date(`${filters.from}T00:00:00`).toISOString(), to: filters.to && dayAfter(filters.to),
    },
  };
}

export function ChangeFilters({ state, withMajor = false }: { state: ReturnType<typeof useChangeFilters>; withMajor?: boolean }) {
  const { filters, set } = state;
  return (
    <div className="flex flex-wrap items-center gap-3 border-b border-line p-4">
      <input type="search" aria-label="Search changes" placeholder="Search the changed text" defaultValue={filters.q} onChange={(e) => set('q', e.target.value)} className={`${CONTROL} flex-1 basis-56`} />
      <select aria-label="Category" value={filters.category} onChange={(e) => set('category', e.target.value)} className={CONTROL}>
        <option value="">All categories</option>{CATEGORIES.map((c) => <option key={c} value={c}>{CATEGORY_LABEL[c]}</option>)}
      </select>
      <label className="flex items-center gap-2 text-sm text-muted">From<input type="date" value={filters.from} max={filters.to || undefined} onChange={(e) => set('from', e.target.value)} className={CONTROL} /></label>
      <label className="flex items-center gap-2 text-sm text-muted">To<input type="date" value={filters.to} min={filters.from || undefined} onChange={(e) => set('to', e.target.value)} className={CONTROL} /></label>
      {withMajor && (
        <label className="flex items-center gap-2 text-sm"><input type="checkbox" className="size-4 accent-brand" checked={filters.significantOnly} onChange={(e) => set('major', e.target.checked ? '1' : '')} />Hide minor</label>
      )}
    </div>
  );
}
