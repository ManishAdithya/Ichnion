import AxeBuilder from '@axe-core/playwright';
import { expect, type Page, test } from '@playwright/test';
import { randomUUID } from 'node:crypto';
import { addMonitor, checkNow, email, emailCount, PASSWORD, publish, signUp } from './support';

const OLD = '<h1>Graduate Engineer</h1><p>Applications close on January 20.</p><p>Candidates must have no active backlogs.</p>';
const NEW = '<h1>Graduate Engineer</h1><p>Applications close on January 25.</p><p>Candidates may have up to two active backlogs.</p>';

test('from sign-up to a detected, compared, notified and shared change', async ({ page, browser }) => {
  const path = `/job-${randomUUID()}`;
  const url = await publish(path, OLD);
  const address = await signUp(page);

  await addMonitor(page, url, { name: 'Dream job', job: true });
  await publish(path, NEW);
  await checkNow(page);

  const change = page.getByRole('link', { name: /Application deadline updated|Backlog restriction updated|Deadline modified/ }).first();
  await expect(change).toBeVisible({ timeout: 45_000 });
  await change.click();
  const recognised = page.getByRole('heading', { name: 'What Ichnion recognised' }).locator('xpath=ancestor::section');
  await expect(recognised).toContainText('No active backlogs');
  await expect(recognised).toContainText('Maximum 2 active backlogs');
  await expect(recognised).toContainText('January 20');
  await expect(page.locator('ins', { hasText: '25' }).first()).toBeVisible();
  await expect(page.locator('del', { hasText: '20' }).first()).toBeVisible();
  const changeUrl = page.url();

  await page.getByRole('link', { name: 'Compare full pages' }).click();
  await expect(page.getByLabel('Earlier version')).toBeVisible();
  await expect(page.getByRole('cell', { name: 'Applications close on January 25.' })).toBeVisible();

  // The notification arrives in the app and once by email, and can be read.
  await page.getByRole('link', { name: /^Notifications/ }).click();
  await expect(page.getByText(/^Dream job: /)).toBeVisible();
  await expect(page.getByRole('link', { name: 'Notifications 1 unread' })).toBeVisible();
  expect(await email(address, 'Dream job')).toContain(changeUrl);
  await page.getByRole('button', { name: 'Mark all as read' }).click();
  await expect(page.getByRole('link', { name: 'Notifications', exact: true })).toBeVisible();
  expect(await emailCount(address, 'Dream job')).toBe(1);

  await page.getByRole('link', { name: 'Dashboard', exact: true }).click();
  await expect(page.locator('dt', { hasText: 'Changes detected' }).locator('xpath=following-sibling::dd[1]')).toHaveText('1');

  // Shared by link: a visitor sees the change but not the private monitor name.
  await page.goto(changeUrl);
  await page.getByRole('button', { name: 'Share', exact: true }).click();
  await page.getByLabel('Public title').fill('Example Corp extends its deadline');
  await page.getByRole('button', { name: 'Create link' }).click();
  const link = await page.getByRole('dialog').locator('code').innerText();
  const visitor = await (await browser.newContext()).newPage();
  await visitor.goto(link);
  await expect(visitor.getByRole('heading', { name: 'Example Corp extends its deadline' })).toBeVisible();
  await expect(visitor.getByText('Dream job')).toHaveCount(0);
  await visitor.context().close();
});

test('content from a hostile page is shown, never run', async ({ page }) => {
  const path = `/xss-${randomUUID()}`;
  const url = await publish(path, '<p>Safe</p>');
  await signUp(page);
  let dialogs = 0;
  page.on('dialog', (d) => { dialogs++; void d.dismiss(); });
  await addMonitor(page, url, { name: 'Hostile' });
  await publish(path, '<p>Price $5 &lt;img src=x onerror=alert(1)&gt;</p><script>alert(2)</script>');
  await checkNow(page);
  await page.getByRole('link', { name: /Price/ }).first().click({ timeout: 45_000 });
  await expect(page.getByText('<img src=x onerror=alert(1)>').first()).toBeVisible();
  expect(dialogs).toBe(0);
  expect(await page.locator('main img').count()).toBe(0);
});

test('JavaScript pages render, and the browser cannot reach internal addresses', async ({ page }) => {
  await signUp(page);
  await page.goto('/app/monitors/new');
  await page.getByLabel('Address').fill('http://fixture.test:8089/rendered');
  await page.getByRole('button', { name: 'Preview content' }).click();
  await expect(page.getByText(/No readable text was found/)).toBeVisible({ timeout: 45_000 });
  await page.getByLabel("Run the page's JavaScript").check();
  await page.getByRole('button', { name: 'Preview content' }).click();
  await expect(page.getByText('Built by JavaScript.')).toBeVisible({ timeout: 60_000 });
  await expect(page.getByText('LEAK')).toHaveCount(0);
});

test('refused addresses explain themselves', async ({ page }) => {
  await signUp(page);
  await page.goto('/app/monitors/new');
  for (const [url, message] of [
    ['http://169.254.169.254/latest/meta-data/', 'Use a domain name, not an IP address'],
    ['http://postgres:5432/', 'not on the public internet'],
    ['http://fixture.test:8089/private', 'robots.txt does not allow'],
  ] as const) {
    await page.getByLabel('Address').fill(url);
    await page.getByRole('button', { name: 'Preview content' }).click();
    await expect(page.getByRole('alert')).toContainText(message, { timeout: 45_000 });
  }
});

test('sign out, sign in again, organise and delete', async ({ page }) => {
  const url = await publish(`/org-${randomUUID()}`, '<p>Something</p>');
  const address = await signUp(page);
  await page.getByRole('button', { name: 'Sign out' }).click();
  await page.goto('/app/collections');
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  await page.getByLabel('Email').fill(address);
  await page.getByLabel('Password').fill(PASSWORD);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/app\/collections/);

  await page.getByRole('button', { name: 'New collection' }).first().click();
  await page.getByLabel('Name').fill('Jobs');
  await page.getByRole('button', { name: 'Save' }).click();
  await addMonitor(page, url, { name: 'Short lived' });
  await page.getByRole('button', { name: 'Jobs' }).click();
  await expect(page.getByRole('button', { name: 'Jobs' })).toHaveAttribute('aria-pressed', 'true');
  await page.getByRole('button', { name: 'Delete' }).click();
  await page.getByRole('button', { name: 'Delete monitor' }).click();
  await expect(page.getByText('You are not watching anything yet')).toBeVisible();
});

const audit = async (page: Page, path: string) => {
  await page.goto(path);
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
  await expect(page.getByRole('status', { name: 'Loading' })).toHaveCount(0);
  const { violations } = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21aa']).analyze();
  expect.soft(violations.map((v) => `${path}: ${v.id} ${v.nodes.map((n) => n.target).join(' ')}`)).toEqual([]);
  expect.soft(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth), `${path} scrolls sideways`).toBeLessThanOrEqual(0);
};

for (const colorScheme of ['light', 'dark'] as const) {
  // Also proves the site works with motion turned off. The other tests run with every animation on.
  test(`accessible on a desktop in ${colorScheme} mode`, async ({ browser }) => {
    const context = await browser.newContext({ colorScheme, reducedMotion: 'reduce', viewport: { width: 1440, height: 900 } });
    const page = await context.newPage();
    await signUp(page);
    for (const path of ['/', '/app', '/app/notifications', '/app/monitors/new']) await audit(page, path);
    await context.close();
  });

  test(`accessible on a phone in ${colorScheme} mode`, async ({ browser }) => {
    const context = await browser.newContext({ colorScheme, reducedMotion: 'reduce', viewport: { width: 375, height: 800 } });
    const page = await context.newPage();
    const errors: string[] = [];
    page.on('console', (m) => { if (m.type() === 'error' && !m.text().includes('401')) errors.push(m.text()); });
    await signUp(page);
    const site = `/a11y-${randomUUID()}`;
    await addMonitor(page, await publish(site, OLD), { name: 'Audited', job: true });
    const monitor = new URL(page.url()).pathname;
    await publish(site, NEW);
    await checkNow(page);
    const change = page.getByRole('main').locator('a[href^="/app/changes/"]').first();
    await expect(change).toBeVisible({ timeout: 45_000 });
    for (const path of [monitor, `${monitor}/edit`, `${monitor}/compare`, await change.getAttribute('href') as string, '/', '/explore', '/privacy', '/bot', '/app', '/app/monitors', '/app/monitors/new', '/app/changes', '/app/notifications', '/app/collections', '/app/settings', '/nowhere']) {
      await audit(page, path);
    }
    await context.clearCookies();
    for (const path of ['/login', '/register', '/forgot-password']) await audit(page, path);
    expect(errors).toEqual([]);
    await context.close();
  });
}
