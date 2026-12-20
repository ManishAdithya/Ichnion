import { expect, type Page } from '@playwright/test';
import { randomUUID } from 'node:crypto';

const MAILPIT = process.env.MAILPIT_URL ?? 'http://localhost:8025';
const FIXTURE = process.env.FIXTURE_URL ?? 'http://localhost:8089';
export const PASSWORD = 'a long test passphrase';

/** Replaces a page on the fixture site and returns the address the worker uses for it. */
export async function publish(path: string, body: string): Promise<string> {
  const html = `<!doctype html><html lang="en"><head><title>Example Corp careers</title></head><body><nav>Menu</nav><main>${body}</main></body></html>`;
  const response = await fetch(FIXTURE + path, { method: 'PUT', body: html });
  expect(response.status).toBe(204);
  return `http://fixture.test:8089${path}`;
}

/** Waits for an email and returns its text. */
export async function email(to: string, subject: string): Promise<string> {
  let text = '';
  await expect.poll(async () => {
    const found = await (await fetch(`${MAILPIT}/api/v1/search?query=${encodeURIComponent(`to:${to} subject:"${subject}"`)}`)).json();
    const id = found.messages?.[0]?.ID;
    if (id) text = (await (await fetch(`${MAILPIT}/api/v1/message/${id}`)).json()).Text;
    return text;
  }, { timeout: 60_000, message: `email "${subject}" to ${to}` }).not.toBe('');
  return text;
}

export async function emailCount(to: string, subject: string): Promise<number> {
  return (await (await fetch(`${MAILPIT}/api/v1/search?query=${encodeURIComponent(`to:${to} subject:"${subject}"`)}`)).json()).messages_count;
}

/** Registers, follows the link in the email and signs in, all through the interface. */
export async function signUp(page: Page, address = `e2e-${randomUUID()}@mail.test`): Promise<string> {
  await page.goto('/register');
  await page.getByLabel('Name').fill('Asha');
  await page.getByLabel('Email').fill(address);
  await page.getByLabel('Password').fill(PASSWORD);
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page.getByRole('heading', { name: 'Check your email' })).toBeVisible();

  const link = /https?:\/\/\S+#token=\S+/.exec(await email(address, 'Confirm your Ichnion account'))?.[0];
  const url = new URL(link as string);
  await page.goto(url.pathname + url.hash);
  await page.getByRole('button', { name: 'Confirm my email' }).click();
  await page.getByRole('main').getByRole('link', { name: 'Sign in' }).click();
  await signIn(page, address);
  return address;
}

export async function signIn(page: Page, address: string) {
  await page.getByLabel('Email').fill(address);
  await page.getByLabel('Password').fill(PASSWORD);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
}

export async function addMonitor(page: Page, url: string, options: { name: string; job?: boolean }) {
  await page.goto('/app/monitors/new');
  await page.getByLabel('Address').fill(url);
  if (options.job) await page.getByLabel('What kind of page is it?').selectOption('JOB');
  await page.getByRole('button', { name: 'Preview content' }).click();
  await expect(page.getByText(/lines? of text/)).toBeVisible({ timeout: 45_000 });
  await page.getByLabel('Name').fill(options.name);
  await page.getByRole('button', { name: 'Start monitoring' }).click();
  await expect(page.getByRole('heading', { name: options.name })).toBeVisible();
  await expect(page.getByText('No changes yet')).toBeVisible({ timeout: 45_000 });
}

export async function checkNow(page: Page) {
  await page.getByRole('button', { name: 'Check now' }).click();
}
