// Measures API response times against the local stack with a realistic amount of data for one account.
//   ICHNION_REQUESTS_PER_MINUTE=1000000 docker compose up -d --wait && node scripts/load-test.mjs
// It creates a throwaway account with 25 monitors, 20,000 checks and 5,000 changes, and deletes it at the end.
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';

const BASE = process.env.BASE_URL ?? 'http://localhost:8080';
const PATHS = process.env.PATHS?.split(',') ?? ['/api/me', '/api/dashboard', '/api/monitors', '/api/changes', '/api/changes?q=after', '/api/notifications', '/api/public/changes'];
const SECONDS = Number(process.env.SECONDS_PER_PATH ?? 8);
const CONCURRENCY = Number(process.env.CONCURRENCY ?? 20);
const sql = (text) => execFileSync('docker', ['compose', 'exec', '-T', 'postgres', 'psql', '-qAt', '-U', 'ichnion', '-v', 'ON_ERROR_STOP=1'], { input: text }).toString().trim();

const email = `load-${randomUUID()}@mail.test`;
const password = randomUUID();
const jar = new Map();
async function call(method, path, body) {
  const response = await fetch(BASE + path, {
    method,
    headers: { 'Content-Type': 'application/json', Cookie: [...jar].map(([k, v]) => `${k}=${v}`).join('; '), 'X-XSRF-TOKEN': jar.get('XSRF-TOKEN') ?? '' },
    body: body && JSON.stringify(body),
  });
  for (const cookie of response.headers.getSetCookie()) {
    const [, name, value] = /^([^=]+)=([^;]*)/.exec(cookie);
    jar.set(name, value);
  }
  await response.arrayBuffer();
  return response.status;
}
const expect = (status, wanted, what) => { if (status !== wanted) throw new Error(`${what}: HTTP ${status}`); };

await call('GET', '/api/auth/csrf');
expect(await call('POST', '/api/auth/register', { email, password, displayName: 'Load' }), 202, 'register');
try {
  sql(`UPDATE users SET email_verified_at = now() WHERE email = '${email}';
    INSERT INTO monitors (id, user_id, name, url, interval_minutes, next_check_at, last_checked_at)
      SELECT gen_random_uuid(), u.id, 'Load ' || n, 'https://load.site.com/' || n, 1440, now() + interval '1 day', now() FROM users u, generate_series(1, 25) n WHERE u.email = '${email}';
    CREATE TEMP TABLE m AS SELECT m.id, row_number() OVER () AS n FROM monitors m JOIN users u ON u.id = m.user_id WHERE u.email = '${email}';
    INSERT INTO monitoring_jobs (id, monitor_id, trigger_type, scheduled_for, status, outcome, correlation_id, created_at, finished_at)
      SELECT gen_random_uuid(), m.id, 'SCHEDULED', t, CASE WHEN i % 20 = 0 THEN 'FAILED' ELSE 'SUCCEEDED' END, 'UNCHANGED', 'load', t, t
      FROM m, generate_series(1, 800) i, LATERAL (SELECT now() - i * interval '1 hour' AS t) x;
    CREATE TEMP TABLE s AS SELECT gen_random_uuid() AS id, m.id AS monitor_id, i FROM m, generate_series(1, 200) i;
    INSERT INTO snapshots (id, monitor_id, job_id, content_hash, structure_hash, text_object_key, source_object_key, final_url, http_status, byte_size, line_count, extraction, captured_at, last_seen_at)
      SELECT id, monitor_id, gen_random_uuid(), md5(id::text), 's', 'load/' || id, 'load-source/' || id, 'https://load.site.com/', 200, 1000, 50,
             '{"version":1,"config":"c","structure":{},"jobFields":{},"truncated":false}', now() - i * interval '4 hours', now() - i * interval '4 hours' FROM s;
    INSERT INTO changes (id, monitor_id, snapshot_id, previous_hash, current_hash, previous_seen_at, category, headline, old_value, new_value, segments, observations, structure_delta, score, score_breakdown, significant, correlation_id, event_published_at, detected_at)
      SELECT gen_random_uuid(), monitor_id, id, 'a', 'b', now(), (ARRAY['DEADLINE','PRICE','GENERAL','POLICY'])[1 + i % 4], 'Deadline modified', 'January 20', 'January 25',
             jsonb_build_array(jsonb_build_object('type', 'MODIFIED', 'oldText', repeat('before ', 60), 'newText', repeat('after ', 60))), '[]', '{}', 50,
             '{"score":50,"categoryPoints":40,"keywordPoints":0,"magnitudePoints":10,"preferencePoints":0,"matchedKeywords":[],"changedRatio":0.1,"significant":true}', true, 'load', now(), now() - i * interval '4 hours' FROM s;`);
  expect(await call('POST', '/api/auth/login', { email, password }), 200, 'login');

  console.log(`${CONCURRENCY} concurrent clients, ${SECONDS} s per path\n`);
  console.log('path                                  req/s    median       p95       p99   errors');
  for (const path of PATHS) {
    const times = [];
    let errors = 0;
    const end = performance.now() + SECONDS * 1000;
    await Promise.all(Array.from({ length: CONCURRENCY }, async () => {
      while (performance.now() < end) {
        const start = performance.now();
        if (await call('GET', path) !== 200) errors++;
        times.push(performance.now() - start);
      }
    }));
    times.sort((a, b) => a - b);
    const at = (q) => `${times[Math.floor(q * (times.length - 1))].toFixed(0)} ms`.padStart(9);
    console.log(`${path.padEnd(34)} ${(times.length / SECONDS).toFixed(0).padStart(8)} ${at(0.5)} ${at(0.95)} ${at(0.99)} ${String(errors).padStart(8)}`);
  }
} finally {
  sql(`DELETE FROM users WHERE email = '${email}'; DELETE FROM storage_deletions WHERE object_key LIKE 'load%';`);
}
