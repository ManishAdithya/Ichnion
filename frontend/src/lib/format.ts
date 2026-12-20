import type { Category, JobField, Sensitivity } from './api';

export const CATEGORY_LABEL: Record<Category, string> = {
  DEADLINE: 'Deadline', ELIGIBILITY: 'Eligibility', PRICE: 'Price', AVAILABILITY: 'Availability', POLICY: 'Policy', GENERAL: 'General',
};
export const CATEGORIES = Object.keys(CATEGORY_LABEL) as Category[];

export const FIELD_LABEL: Record<JobField, string> = {
  GRADUATION_YEAR: 'Graduation year', MIN_CGPA: 'Minimum CGPA', BACKLOGS: 'Backlog restriction', ELIGIBILITY: 'Eligibility criteria',
  SKILLS: 'Required skills', DEADLINE: 'Application deadline', LOCATION: 'Hiring location',
};

export const SENSITIVITY_LABEL: Record<Sensitivity, string> = {
  HIGH: 'High: tell me about every change', MEDIUM: 'Medium: skip trivial edits', LOW: 'Low: only major changes',
};

const INTERVALS: Record<number, string> = { 60: 'Every hour', 360: 'Every 6 hours', 720: 'Every 12 hours', 1440: 'Daily' };
export const intervalLabel = (minutes: number) => INTERVALS[minutes] ?? `Every ${minutes} minutes`;

const dateTimeFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
const dayFormat = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric' });
const relativeFormat = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });

export const dateTime = (iso: string) => dateTimeFormat.format(new Date(iso));
/** For a calendar date such as 2026-01-20, which must not shift with the reader's time zone. */
export const shortDay = (day: string) => dayFormat.format(new Date(`${day}T00:00:00`));

export function relative(iso: string, now = Date.now()): string {
  const seconds = (new Date(iso).getTime() - now) / 1000;
  const size = Math.abs(seconds);
  if (size < 45) return seconds <= 0 ? 'just now' : 'in a moment';
  if (size < 3600) return relativeFormat.format(Math.round(seconds / 60), 'minute');
  if (size < 86_400) return relativeFormat.format(Math.round(seconds / 3600), 'hour');
  return relativeFormat.format(Math.round(seconds / 86_400), 'day');
}

export const bytes = (n: number) => (n < 1024 ? `${n} B` : n < 1_048_576 ? `${(n / 1024).toFixed(1)} KB` : `${(n / 1_048_576).toFixed(1)} MB`);

export function hostOf(url: string): string {
  try {
    return new URL(url).host;
  } catch {
    return url;
  }
}

/** Page addresses come from the backend, but a link must never carry a script. */
export const safeHref = (url: string) => (/^https?:\/\//i.test(url) ? url : undefined);
