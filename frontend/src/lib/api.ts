/** Typed client for the Ichnion API. Sessions live in an HttpOnly cookie; the CSRF token is echoed in a header. */

export type Category = 'DEADLINE' | 'ELIGIBILITY' | 'PRICE' | 'AVAILABILITY' | 'POLICY' | 'GENERAL';
export type Sensitivity = 'LOW' | 'MEDIUM' | 'HIGH';
export type MonitorKind = 'GENERAL' | 'JOB';
export type MonitorStatus = 'ACTIVE' | 'PAUSED' | 'SUSPENDED';
export type JobField = 'GRADUATION_YEAR' | 'MIN_CGPA' | 'BACKLOGS' | 'ELIGIBILITY' | 'SKILLS' | 'DEADLINE' | 'LOCATION';

export interface Page<T> { items: T[]; total: number; page: number; size: number }

export interface Profile {
  id: string; email: string; displayName: string; role: 'USER' | 'ADMIN'; emailNotifications: boolean; emailMinScore: number;
  defaultIntervalMinutes: number; defaultSensitivity: Sensitivity; retentionDays: number; createdAt: string;
}
export interface Config { monitorsPerUser: number; manualChecksPerHour: number; renderEnabled: boolean; intervals: number[] }

export interface MonitorItem {
  id: string; name: string; url: string; kind: MonitorKind; status: MonitorStatus; intervalMinutes: number; lastCheckedAt: string | null;
  nextCheckAt: string; lastErrorCode: string | null; lastErrorMessage: string | null; checking: boolean; changeCount: number;
  latestChangeId: string | null; latestChangeHeadline: string | null; latestChangeCategory: Category | null; latestChangeAt: string | null;
}
export interface MonitorInput {
  name: string; url: string; kind: MonitorKind; intervalMinutes: number; cssSelector: string; renderJs: boolean; sensitivity: Sensitivity;
  keywords: string[]; categories: Category[]; notifyInApp: boolean; notifyEmail: boolean;
}
export interface Monitor extends Omit<MonitorInput, 'cssSelector'> {
  id: string; cssSelector: string | null; status: MonitorStatus; lastCheckedAt: string | null; lastSuccessAt: string | null;
  nextCheckAt: string; lastErrorCode: string | null; lastErrorMessage: string | null; consecutiveFailures: number; createdAt: string;
  checking: boolean; snapshotCount: number; changeCount: number; collectionIds: string[];
}
export interface Job {
  id: string; triggerType: string; status: 'PENDING' | 'QUEUED' | 'RUNNING' | 'RETRY' | 'SUCCEEDED' | 'FAILED';
  outcome: 'BASELINE' | 'UNCHANGED' | 'CHANGED' | null; attempts: number; errorCode: string | null; errorMessage: string | null;
  fetchMs: number | null; detectMs: number | null; correlationId: string; createdAt: string; finishedAt: string | null;
}
export interface ExtractedField { value: string | null; source: string }
export type JobFields = Partial<Record<JobField, ExtractedField>>;
export interface PreviewResult { finalUrl: string; title: string; lines: string[]; totalLines: number; contentHash: string; jobFields: JobFields }
export interface Preview { id: string; status: 'PENDING' | 'SUCCEEDED' | 'FAILED'; result: PreviewResult | null; errorCode: string | null; errorMessage: string | null }

export interface Token { op: 'EQUAL' | 'INSERT' | 'DELETE'; text: string }
export interface Segment {
  type: 'EQUAL' | 'ADDED' | 'REMOVED' | 'MODIFIED'; oldLine: number | null; newLine: number | null;
  oldText: string | null; newText: string | null; tokens: Token[] | null;
}
export interface Observation {
  category: Category; label: string; oldValue: string | null; newValue: string | null; oldSource: string | null; newSource: string | null; rule: string;
}
export interface Relevance {
  score: number; categoryPoints: number; keywordPoints: number; magnitudePoints: number; preferencePoints: number;
  matchedKeywords: string[]; changedRatio: number; significant: boolean;
}
export interface ChangeItem {
  id: string; monitorId: string; monitorName: string; url: string; category: Category; headline: string; oldValue: string | null;
  newValue: string | null; score: number; significant: boolean; repeated: boolean; detectedAt: string;
}
export interface ChangeDetail extends ChangeItem {
  segments: Segment[]; observations: Observation[]; structureDelta: Record<string, number>; relevance: Relevance;
  previousSnapshotId: string | null; snapshotId: string; previousHash: string; currentHash: string; previousSeenAt: string; correlationId: string;
}
export interface Snapshot {
  id: string; monitorId: string; contentHash: string; structureHash: string; finalUrl: string; httpStatus: number; pageTitle: string | null;
  byteSize: number; lineCount: number; capturedAt: string; lastSeenAt: string; structure: Record<string, number>; jobFields: JobFields; truncated: boolean;
}
export interface Comparison { from: Snapshot; to: Snapshot; sameSettings: boolean; rows: Segment[] }
export interface Day { day: string; changes: number; succeeded: number; failed: number; notifications: number; emails: number }
export interface Dashboard {
  days: number;
  totals: { activeMonitors: number; totalMonitors: number; checksCompleted: number; checksFailed: number; changesDetected: number; unreadNotifications: number };
  daily: Day[]; categories: { category: Category; count: number }[];
}
export interface Notification {
  id: string; type: 'CHANGE' | 'MONITOR_SUSPENDED'; title: string; body: string; important: boolean; monitorId: string | null;
  changeId: string | null; readAt: string | null; createdAt: string; emailStatus: 'PENDING' | 'SENDING' | 'SENT' | 'FAILED' | 'UNKNOWN' | null;
}
export interface Collection { id: string; name: string; description: string | null; createdAt: string; monitorCount: number; recentChanges: number }
export interface Session { id: string; userAgent: string | null; ipAddress: string | null; createdAt: string; lastSeenAt: string; current: boolean }
export interface Share { slug: string; status: 'UNLISTED' | 'PENDING' | 'LISTED' | 'REJECTED' | 'REMOVED'; title: string; sourceUrl: string; reviewNote: string | null }
export interface PublicItem {
  slug: string; title: string; sourceUrl: string; category: Category; headline: string; oldValue: string | null; newValue: string | null; detectedAt: string;
}
export interface PublicDetail extends PublicItem { segments: Segment[]; previousHash: string; currentHash: string; previousSeenAt: string; listed: boolean }
export interface PendingRecord extends PublicItem { id: string; segments: Segment[]; createdAt: string }
export interface AbuseReport { id: string; slug: string; title: string; recordStatus: string; reason: string; details: string | null; createdAt: string }

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fields: Record<string, string>;
  readonly correlationId: string | undefined;

  constructor(status: number, code: string, message: string, fields: Record<string, string> = {}, correlationId?: string) {
    super(message);
    this.status = status;
    this.code = code;
    this.fields = fields;
    this.correlationId = correlationId;
  }
}

function csrfToken(): string | undefined {
  return document.cookie.split('; ').find((c) => c.startsWith('XSRF-TOKEN='))?.slice('XSRF-TOKEN='.length);
}

/** True when the interface is hosted without a server, as on Vercel. Nothing a visitor types leaves the browser. */
export const PREVIEW_ONLY = import.meta.env.VITE_PREVIEW_ONLY === 'true';

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  if (PREVIEW_ONLY) {
    throw path === '/me' ? new ApiError(401, 'UNAUTHENTICATED', 'Please sign in')
      : new ApiError(0, 'PREVIEW_ONLY', 'This is a preview of the interface. Accounts and monitoring are not switched on here yet');
  }
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (method !== 'GET') {
    if (!csrfToken()) await fetch('/api/auth/csrf');
    headers['X-XSRF-TOKEN'] = csrfToken() ?? '';
  }
  let response: Response;
  try {
    response = await fetch(`/api${path}`, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch {
    throw new ApiError(0, 'OFFLINE', 'Ichnion could not be reached. Check your connection and try again');
  }
  const text = await response.text();
  let data: unknown;
  try {
    data = text ? JSON.parse(text) : undefined;
  } catch {
    data = undefined;
  }
  if (!response.ok) {
    const p = (data ?? {}) as { code?: string; detail?: string; fields?: Record<string, string>; correlationId?: string };
    throw new ApiError(response.status, p.code ?? 'UNKNOWN', p.detail ?? 'Something went wrong. Please try again', p.fields, p.correlationId);
  }
  return data as T;
}

export const api = {
  get: <T>(path: string) => request<T>('GET', path),
  post: <T = void>(path: string, body?: unknown) => request<T>('POST', path, body),
  put: <T = void>(path: string, body?: unknown) => request<T>('PUT', path, body),
  delete: <T = void>(path: string) => request<T>('DELETE', path),
};

/** Builds a query string, leaving out empty values. */
export function query(params: Record<string, string | number | boolean | null | undefined>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== '' && value !== false) search.set(key, String(value));
  }
  const text = search.toString();
  return text ? `?${text}` : '';
}
