import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api, query, type Segment } from './api';
import { foldRows } from './fold';
import { hostOf, relative, safeHref } from './format';

const row = (type: Segment['type'], n: number): Segment => ({ type, oldLine: n, newLine: n, oldText: 'a', newText: 'a', tokens: null });

describe('foldRows', () => {
  const rows = Array.from({ length: 20 }, (_, i) => row(i === 10 ? 'MODIFIED' : 'EQUAL', i));

  it('keeps context around a change and folds the rest', () => {
    const blocks = foldRows(rows, new Set());
    expect(blocks.map((b) => (b.kind === 'gap' ? `gap${b.count}` : b.row.oldLine))).toEqual(['gap8', 8, 9, 10, 11, 12, 'gap7']);
  });

  it('opens one gap without touching the others', () => {
    expect(foldRows(rows, new Set([0]))).toHaveLength(14);
  });
});

describe('format', () => {
  it('refuses links that are not web addresses', () => {
    expect(safeHref('javascript:alert(1)')).toBeUndefined();
    expect(safeHref('https://site.com/a')).toBe('https://site.com/a');
    expect(hostOf('not a url')).toBe('not a url');
  });

  it('describes time in both directions', () => {
    const now = Date.parse('2026-01-01T12:00:00Z');
    expect(relative('2026-01-01T11:59:50Z', now)).toBe('just now');
    expect(relative('2026-01-01T10:00:00Z', now)).toContain('2');
    expect(relative('2026-01-01T15:00:00Z', now)).toContain('3');
  });

  it('leaves empty values out of a query string', () => {
    expect(query({ q: 'a b', page: 0, status: '', x: undefined, y: false })).toBe('?q=a+b&page=0');
  });
});

describe('api client', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('sends the CSRF token with writes and turns problems into errors', async () => {
    document.cookie = 'XSRF-TOKEN=abc';
    const fetch = vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'VALIDATION', detail: 'No', fields: { name: 'Required' } }), { status: 400 }));
    vi.stubGlobal('fetch', fetch);
    const error = await api.post('/monitors', { name: '' }).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 400, code: 'VALIDATION', fields: { name: 'Required' } });
    expect(fetch.mock.calls[0]?.[1].headers['X-XSRF-TOKEN']).toBe('abc');
  });

  it('survives an error page that is not JSON', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('<html>Bad gateway</html>', { status: 502 })));
    await expect(api.get('/me')).rejects.toMatchObject({ status: 502, code: 'UNKNOWN' });
  });
});
