import { keepPreviousData, useMutation, useQuery } from '@tanstack/react-query';
import { Compass, Flag } from 'lucide-react';
import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { ChangeFilters, useChangeFilters } from '../components/ChangeFilters';
import { BeforeAfter, SideBySide } from '../components/Diff';
import { Button, Card, CategoryBadge, Dialog, Empty, ErrorNote, Field, INPUT, PageHeader, Pagination, QueryView, SelectField } from '../components/ui';
import { api, type Page, type PublicDetail, type PublicItem, query } from '../lib/api';
import { formValues } from '../lib/form';
import { dateTime, hostOf, safeHref } from '../lib/format';

export function Explore() {
  const state = useChangeFilters();
  const request = { ...state.request, significantOnly: undefined };
  const records = useQuery({
    queryKey: ['public', request], placeholderData: keepPreviousData, queryFn: () => api.get<Page<PublicItem>>(`/public/changes${query(request)}`),
  });
  return (
    <div className="mx-auto max-w-7xl px-4 py-10 sm:px-8">
      <PageHeader title="Explore public changes" description="Changes that people chose to share and a moderator approved." />
      <Card>
        <ChangeFilters state={state} />
        <QueryView query={records}>
          {(result) => result.items.length ? (
            <>
              <ul className="settle divide-y divide-line">
                {result.items.map((r) => (
                  <li key={r.slug} className="px-5 py-5 transition-colors hover:bg-raised/50">
                    <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
                      <CategoryBadge category={r.category} />
                      <Link viewTransition to={`/explore/${r.slug}`} className="font-medium hover:underline">{r.title}</Link>
                      <span className="ml-auto text-sm text-muted">{dateTime(r.detectedAt)}</span>
                    </div>
                    <p className="mt-1 text-sm text-muted">{r.headline} on {hostOf(r.sourceUrl)}</p>
                    <div className="mt-3 max-w-3xl"><BeforeAfter oldValue={r.oldValue} newValue={r.newValue} /></div>
                  </li>
                ))}
              </ul>
              <Pagination page={result.page} size={result.size} total={result.total} onPage={(p) => state.set('page', p ? String(p) : '')} />
            </>
          ) : (
            <Empty icon={<Compass className="size-7" />} title={state.active ? 'Nothing matches' : 'Nothing has been shared yet'}>
              {state.active ? 'Try other words or a wider date range.' : 'Approved records will appear here.'}
            </Empty>
          )}
        </QueryView>
      </Card>
    </div>
  );
}

export function PublicRecord() {
  const { slug = '' } = useParams();
  const [reporting, setReporting] = useState(false);
  const record = useQuery({ queryKey: ['public', slug], queryFn: () => api.get<PublicDetail>(`/public/changes/${encodeURIComponent(slug)}`) });
  return (
    <div className="mx-auto max-w-7xl px-4 py-10 sm:px-8">
      <QueryView query={record}>
        {(r) => (
          <>
            <PageHeader title={r.title} description={<span className="flex flex-wrap items-center gap-3"><CategoryBadge category={r.category} />{r.headline}</span>}
              actions={<Button variant="ghost" onClick={() => setReporting(true)}><Flag className="size-4" aria-hidden />Report</Button>} />
            <div className="space-y-6">
              <BeforeAfter oldValue={r.oldValue} newValue={r.newValue} size="lg" />
              <Card title="What the page said">
                <SideBySide rows={r.segments} oldLabel={`Last seen ${dateTime(r.previousSeenAt)}`} newLabel={`Seen ${dateTime(r.detectedAt)}`} />
              </Card>
              <Card title="Evidence">
                <dl className="space-y-3 px-5 py-4 text-sm">
                  <div><dt className="text-muted">Source</dt><dd className="[overflow-wrap:anywhere]"><a href={safeHref(r.sourceUrl)} target="_blank" rel="noreferrer noopener nofollow" className="hover:underline">{r.sourceUrl}</a></dd></div>
                  <div><dt className="text-muted">Content hash before (SHA-256)</dt><dd className="font-mono text-xs break-all">{r.previousHash}</dd></div>
                  <div><dt className="text-muted">Content hash after (SHA-256)</dt><dd className="font-mono text-xs break-all">{r.currentHash}</dd></div>
                </dl>
                <p className="border-t border-line px-5 py-3 text-xs text-muted">
                  The change happened some time between the two dates above. Ichnion records what its own checks saw. It is not affiliated with the source website.
                </p>
              </Card>
            </div>
            <Dialog title="Report this record" open={reporting} onClose={() => setReporting(false)}><ReportForm slug={slug} /></Dialog>
          </>
        )}
      </QueryView>
    </div>
  );
}

function ReportForm({ slug }: { slug: string }) {
  const report = useMutation({ mutationFn: (body: object) => api.post(`/public/changes/${encodeURIComponent(slug)}/report`, body) });
  if (report.isSuccess) return <p className="text-sm">Thank you. A moderator will look at it.</p>;
  return (
    <form className="space-y-4" onSubmit={(e) => report.mutate(formValues(e))}>
      {report.error && <ErrorNote error={report.error} />}
      <SelectField label="What is wrong?" name="reason" required>
        <option value="PRIVATE_DATA">It shows private information</option>
        <option value="COPYRIGHT">It infringes copyright</option>
        <option value="MISLEADING">It is misleading</option>
        <option value="ILLEGAL">It is illegal</option>
        <option value="OTHER">Something else</option>
      </SelectField>
      <Field label="Details (optional)">{(a) => <textarea {...a} name="details" rows={4} maxLength={1000} className={INPUT} />}</Field>
      <div className="flex justify-end"><Button type="submit" busy={report.isPending}>Send report</Button></div>
    </form>
  );
}
