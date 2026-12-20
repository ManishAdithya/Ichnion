import type { JobField, JobFields } from '../lib/api';
import { FIELD_LABEL } from '../lib/format';
import { Badge, Empty } from './ui';

/** Facts read from a recruitment page, each beside the line it came from. */
export function JobFieldsTable({ fields }: { fields: JobFields }) {
  const entries = Object.entries(fields) as [JobField, { value: string | null; source: string }][];
  if (entries.length === 0) {
    return <Empty title="No recruitment details recognised">Changes to this page are still tracked as text.</Empty>;
  }
  return (
    <dl className="divide-y divide-line">
      {entries.map(([field, { value, source }]) => (
        <div key={field} className="grid gap-x-6 gap-y-1 px-5 py-3 text-sm sm:grid-cols-[11rem_1fr]">
          <dt className="text-muted">{FIELD_LABEL[field]}</dt>
          <dd className="min-w-0">
            <p className="font-medium [overflow-wrap:anywhere]">{value ?? <Badge tone="warn">Unclear: the page gives more than one value</Badge>}</p>
            <p className="mt-0.5 text-muted [overflow-wrap:anywhere]">From the page: “{source}”</p>
          </dd>
        </div>
      ))}
    </dl>
  );
}
