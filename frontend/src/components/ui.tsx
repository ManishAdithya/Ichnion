import { AlertTriangle, CheckCircle2, ChevronLeft, ChevronRight, Loader2, X } from 'lucide-react';
import { type ComponentProps, type ReactNode, useEffect, useId, useRef } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { Link, type LinkProps } from 'react-router';
import { ApiError, type Category, type MonitorStatus } from '../lib/api';
import { CATEGORY_LABEL } from '../lib/format';
import { useToasts } from '../lib/state';
import { CATEGORY_STRATUM, STRATA } from '../lib/strata';
import { FlatStrata, Swatch } from './Rock';

/** Every button is a slab; the edge colour is the rock you see beneath it. */
const VARIANT = {
  primary: 'push bg-brand text-on-brand hover:bg-brand-hover [--push-edge:var(--c-brand-edge)]',
  secondary: 'push bg-surface text-ink [--push-edge:var(--edge-2)] [--push-line:var(--c-line)]',
  ghost: 'text-muted transition-colors hover:bg-raised hover:text-ink',
  danger: 'push bg-surface text-del hover:bg-del-bg [--push-edge:var(--c-del-strong)] [--push-line:var(--c-del-strong)]',
  chalk: 'push bg-[#f0b7a4] text-[#24122b] hover:bg-[#f8cfc1] [--push-edge:#2c0c28]',
};
type Variant = keyof typeof VARIANT;
const BUTTON = 'inline-flex items-center justify-center gap-2 rounded-[8px] px-4 py-2.5 text-sm font-semibold whitespace-nowrap disabled:cursor-not-allowed disabled:opacity-55';

export function Button({ variant = 'primary', busy = false, className = '', children, disabled, type = 'button', ...rest }:
  ComponentProps<'button'> & { variant?: Variant; busy?: boolean }) {
  return (
    <button type={type} className={`${BUTTON} ${VARIANT[variant]} ${className}`} disabled={disabled || busy} aria-busy={busy || undefined} {...rest}>
      {busy && <Loader2 className="size-4 animate-spin" aria-hidden />}
      {children}
    </button>
  );
}

export function ButtonLink({ variant = 'primary', className = '', ...rest }: LinkProps & { variant?: Variant }) {
  return <Link viewTransition className={`${BUTTON} ${VARIANT[variant]} ${className}`} {...rest} />;
}

/** Without a width, for controls in a toolbar. */
export const CONTROL = 'rounded-[8px] border border-line bg-surface px-3 py-2.5 text-sm shadow-[inset_0_3px_0_var(--c-raised)] transition-[border-color,box-shadow] duration-200 hover:border-muted focus:border-brand focus:shadow-[inset_0_3px_0_var(--c-tint)] text-ink placeholder:text-muted aria-invalid:border-del';
export const INPUT = `w-full ${CONTROL}`;

/** Ties a label, hint and error to one control. */
export function Field({ label, hint, error, children }: {
  label: string; hint?: ReactNode; error?: string;
  children: (props: { id: string; 'aria-describedby': string | undefined; 'aria-invalid': boolean | undefined }) => ReactNode;
}) {
  const id = useId();
  const noteId = `${id}-note`;
  const note = error ?? hint;
  return (
    <div className="space-y-1.5">
      <label htmlFor={id} className="block text-sm font-medium">{label}</label>
      {children({ id, 'aria-describedby': note ? noteId : undefined, 'aria-invalid': error ? true : undefined })}
      {note && <p id={noteId} className={`text-sm ${error ? 'text-del' : 'text-muted'}`}>{note}</p>}
    </div>
  );
}

export function TextField({ label, hint, error, className = '', ...rest }:
  ComponentProps<'input'> & { label: string; hint?: ReactNode; error?: string }) {
  return (
    <Field label={label} hint={hint} error={error}>
      {(a) => <input {...a} {...rest} className={`${INPUT} ${className}`} />}
    </Field>
  );
}

export function SelectField({ label, hint, error, children, ...rest }:
  ComponentProps<'select'> & { label: string; hint?: ReactNode; error?: string }) {
  return (
    <Field label={label} hint={hint} error={error}>
      {(a) => <select {...a} {...rest} className={INPUT}>{children}</select>}
    </Field>
  );
}

export function Checkbox({ label, hint, ...rest }: Omit<ComponentProps<'input'>, 'type'> & { label: string; hint?: string }) {
  const id = useId();
  return (
    <div className="flex gap-3">
      <input id={id} type="checkbox" className="mt-0.5 size-4 shrink-0 accent-brand" {...rest} />
      <label htmlFor={id} className="text-sm">
        <span className="font-medium">{label}</span>
        {hint && <span className="block text-muted">{hint}</span>}
      </label>
    </div>
  );
}

export function Card({ title, action, children, className = '' }:
  { title?: ReactNode; action?: ReactNode; children: ReactNode; className?: string }) {
  return (
    <section className={`slab min-w-0 overflow-hidden ${className}`}>
      {title && (
        <header className="flex flex-wrap items-center justify-between gap-3 border-b border-line px-5 py-3.5">
          <h2 className="text-lg">{title}</h2>
          {action}
        </header>
      )}
      {children}
    </section>
  );
}

export function PageHeader({ title, description, actions }: { title: ReactNode; description?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-8 flex flex-wrap items-end justify-between gap-4">
      <div className="min-w-0">
        <h1 className="text-3xl leading-none sm:text-4xl"><span className="pressed max-w-full [overflow-wrap:anywhere]" style={{ '--width': '112%' } as React.CSSProperties}>{title}</span></h1>
        {description && <div className="mt-3 text-sm text-muted">{description}</div>}
      </div>
      {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
    </div>
  );
}

const TONE = {
  neutral: 'bg-raised text-muted', brand: 'bg-tint text-brand', warn: 'bg-warn-bg text-warn', bad: 'bg-del-bg text-del', good: 'bg-add-bg text-add',
};

export function Badge({ children, tone = 'neutral' }: { children: ReactNode; tone?: keyof typeof TONE }) {
  return <span className={`inline-flex items-center gap-1.5 rounded-[5px] px-2 py-1 text-xs font-semibold whitespace-nowrap ${TONE[tone]}`}>{children}</span>;
}

export function CategoryBadge({ category }: { category: Category }) {
  const { color, lithology } = CATEGORY_STRATUM[category];
  return <Badge><Swatch color={color} lithology={lithology} className="size-3.5" />{CATEGORY_LABEL[category]}</Badge>;
}

export function StatusBadge({ status, checking, failing }: { status: MonitorStatus; checking?: boolean; failing?: boolean }) {
  if (checking) return <Badge tone="brand"><Loader2 className="size-3 animate-spin" aria-hidden />Checking</Badge>;
  if (status === 'SUSPENDED') return <Badge tone="bad"><AlertTriangle className="size-3" aria-hidden />Suspended</Badge>;
  if (status === 'PAUSED') return <Badge>Paused</Badge>;
  if (failing) return <Badge tone="warn"><AlertTriangle className="size-3" aria-hidden />Last check failed</Badge>;
  return <Badge tone="good"><CheckCircle2 className="size-3" aria-hidden />Active</Badge>;
}

export function Empty({ icon, title, children, action }: { icon?: ReactNode; title: string; children?: ReactNode; action?: ReactNode }) {
  return (
    <div className="relative flex flex-col items-center px-6 pt-14 pb-24 text-center">
      {icon && <div className="mb-4 text-brand" aria-hidden>{icon}</div>}
      <p className="font-display text-xl font-bold">{title}</p>
      {children && <p className="mt-2 max-w-md text-sm text-muted">{children}</p>}
      {action && <div className="relative z-10 mt-6">{action}</div>}
      <FlatStrata colors={['#f0b7a4', '#a5325f', '#5c1d55']} className="absolute inset-x-0 bottom-0 h-10 w-full" />
    </div>
  );
}

export function Loading({ rows = 5 }: { rows?: number }) {
  return (
    <div className="space-y-1 p-5" role="status">
      <span className="sr-only">Loading</span>
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className="sediment h-5 rounded-[3px]" style={{ '--i': i, background: STRATA[i % STRATA.length]?.color } as React.CSSProperties} />
      ))}
    </div>
  );
}

export function ErrorNote({ error, retry }: { error: unknown; retry?: () => void }) {
  const message = error instanceof Error ? error.message : 'Something went wrong';
  const reference = error instanceof ApiError && error.status >= 500 ? error.correlationId : undefined;
  return (
    <div role="alert" className="flex items-start gap-3 rounded-[8px] border-l-8 border-del bg-del-bg px-4 py-3 text-sm text-del">
      <AlertTriangle className="mt-0.5 size-4 shrink-0" aria-hidden />
      <div className="min-w-0">
        <p>{message}</p>
        {reference && <p className="mt-1 font-mono text-xs break-all">Reference {reference}</p>}
        {retry && <button type="button" onClick={retry} className="mt-1 font-medium underline">Try again</button>}
      </div>
    </div>
  );
}

/** Shows a query's loading and error states so pages only describe the finished one. */
export function QueryView<T>({ query, children, rows }: {
  query: { data: T | undefined; error: unknown; refetch: () => unknown }; children: (data: T) => ReactNode; rows?: number;
}) {
  if (query.data !== undefined) return <>{children(query.data)}</>;
  if (query.error) return <div className="p-5"><ErrorNote error={query.error} retry={() => void query.refetch()} /></div>;
  return <Loading rows={rows} />;
}

export function Pagination({ page, size, total, onPage }: { page: number; size: number; total: number; onPage: (page: number) => void }) {
  if (total <= size) return null;
  const last = Math.ceil(total / size) - 1;
  return (
    <nav aria-label="Pages" className="flex items-center justify-between gap-3 border-t border-line px-5 py-3 text-sm">
      <span className="text-muted tabular-nums">{page * size + 1} to {Math.min(total, (page + 1) * size)} of {total}</span>
      <div className="flex gap-2">
        <Button variant="secondary" disabled={page === 0} onClick={() => onPage(page - 1)}><ChevronLeft className="size-4" aria-hidden />Previous</Button>
        <Button variant="secondary" disabled={page >= last} onClick={() => onPage(page + 1)}>Next<ChevronRight className="size-4" aria-hidden /></Button>
      </div>
    </nav>
  );
}

/** Native dialog: focus trapping, Escape and the backdrop come from the browser. */
export function Dialog({ title, open, onClose, children }: { title: string; open: boolean; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  const titleId = useId();
  useEffect(() => {
    const dialog = ref.current;
    if (open && !dialog?.open) dialog?.showModal();
    if (!open && dialog?.open) dialog.close();
  }, [open]);
  return (
    <dialog ref={ref} aria-labelledby={titleId} onClose={onClose}
      className="m-auto w-[min(32rem,calc(100vw-2rem))] slab bg-surface p-0 text-ink backdrop:bg-[#24122b]/60">
      {open && (
        <div className="p-6">
          <div className="mb-4 flex items-start justify-between gap-4">
            <h2 id={titleId} className="text-2xl">{title}</h2>
            <button type="button" onClick={onClose} aria-label="Close" className="-m-1 rounded p-1 text-muted hover:bg-raised"><X className="size-5" /></button>
          </div>
          {children}
        </div>
      )}
    </dialog>
  );
}

/** Messages land in a pile, newest at the bottom, and close up as older ones leave. */
export function Toasts() {
  const { toasts, dismiss } = useToasts();
  return (
    <div className="fixed right-4 bottom-4 z-50 w-[min(24rem,calc(100vw-2rem))] space-y-2" role="status" aria-live="polite">
      <AnimatePresence>
        {toasts.map((t) => (
          <motion.div key={t.id} layout initial={{ y: -90, opacity: 0, rotate: -3 }} animate={{ y: 0, opacity: 1, rotate: 0 }} exit={{ x: 420, opacity: 0 }}
            transition={{ type: 'spring', stiffness: 380, damping: 24 }} className="slab flex items-start gap-3 px-4 py-3 text-sm">
            {t.tone === 'success'
              ? <CheckCircle2 className="mt-0.5 size-4 shrink-0 text-add" aria-hidden />
              : <AlertTriangle className="mt-0.5 size-4 shrink-0 text-del" aria-hidden />}
            <p className="min-w-0 flex-1">{t.text}</p>
            <button type="button" onClick={() => dismiss(t.id)} aria-label="Dismiss" className="text-muted hover:text-ink"><X className="size-4" /></button>
          </motion.div>
        ))}
      </AnimatePresence>
    </div>
  );
}

/** Tabs whose marker slides to the chosen one. */
export function Tabs<T extends string>({ items, value, onChange, label, panel }:
  { items: readonly { key: T; label: string }[]; value: T; onChange: (key: T) => void; label: string; panel?: string }) {
  const group = useId();
  return (
    <div role={panel ? 'tablist' : 'group'} aria-label={label} className="inline-flex flex-wrap gap-1 rounded-[9px] bg-raised p-1">
      {items.map((item) => {
        const active = item.key === value;
        const semantics = panel ? { role: 'tab', id: `tab-${item.key}`, 'aria-selected': active, 'aria-controls': panel } : { 'aria-pressed': active };
        return (
          <button key={item.key} type="button" {...semantics} onClick={() => onChange(item.key)}
            className={`relative rounded-[6px] px-4 py-2 text-sm font-semibold transition-colors ${active ? 'text-on-brand' : 'text-muted hover:text-ink'}`}>
            {active && <motion.span layoutId={group} className="absolute inset-0 rounded-[6px] bg-brand" transition={{ type: 'spring', stiffness: 420, damping: 32 }} />}
            <span className="relative">{item.label}</span>
          </button>
        );
      })}
    </div>
  );
}
