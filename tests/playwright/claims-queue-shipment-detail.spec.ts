import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const suffix = () => `${Date.now()}-${Math.random().toString(16).slice(2)}`;

async function registerAndCreateClaim(page) {
  const id = suffix();
  await page.goto(`${baseUrl}/register`);
  await page.getByLabel('Tenant slug').fill(`ui-queue-${id}`);
  await page.getByLabel('Display name', { exact: true }).fill(`UI Queue ${id}`);
  await page.getByLabel('Admin email').fill(`admin-${id}@example.test`);
  await page.getByLabel('Admin display name').fill('UI Queue Admin');
  await page.getByLabel('Default currency').fill('GBP');
  await page.getByRole('button', { name: 'Create tenant' }).click();
  await expect(page.getByText('Tenant registered')).toBeVisible();

  await page.goto(`${baseUrl}/claims/new`);
  await page.locator('select[name="carrier"]').selectOption('dhl');
  await page.getByLabel('Tracking number').fill(`QUEUE-TRACK-${id}`);
  await page.getByLabel('Order reference').fill(`QUEUE-ORDER-${id}`);
  await page.locator('select[name="caseType"]').selectOption('delivery_exception');
  await page.locator('select[name="priority"]').selectOption('high');
  await page.locator('select[name="ownerUserId"]').selectOption({ index: 1 });
  await page.getByLabel('Customer summary').fill(`Queue triage summary ${id}`);
  await page.getByRole('button', { name: 'Create claim' }).click();
  await expect(page.getByRole('heading', { name: 'Claim Detail' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Claim Summary' })).toBeVisible();
  return id;
}

test('claims queue saves filters and supports keyboard triage navigation', async ({ page }) => {
  const id = await registerAndCreateClaim(page);
  await page.goto(`${baseUrl}/claims`);
  await page.keyboard.press('s');
  await expect(page.getByRole('button', { name: /status:/ })).toHaveCount(0);

  await page.goto(`${baseUrl}/claims?status=intake&priority=high&carrier=dhl&caseType=delivery_exception`);
  await expect(page.getByRole('heading', { name: 'Claims Queue' })).toBeVisible();
  await expect(page.getByText(`Queue triage summary ${id}`)).toBeVisible();
  await page.keyboard.press('s');
  await expect(page.getByRole('button', { name: /status: intake/ })).toBeVisible();

  await page.keyboard.press('ArrowDown');
  await page.keyboard.press('Enter');
  await expect(page.getByRole('heading', { name: 'Claim Detail' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Combined Timeline' })).toBeVisible();
  await expect(page).toHaveURL(/\/claims\/[0-9a-f-]+/);
});

test('shipment detail is reachable from the claims queue and shows linked cases', async ({ page }) => {
  const id = await registerAndCreateClaim(page);
  await page.goto(`${baseUrl}/claims?carrier=dhl&caseType=delivery_exception`);

  await page.getByRole('link', { name: `QUEUE-TRACK-${id}` }).click();
  await expect(page.getByRole('heading', { name: `QUEUE-TRACK-${id}` })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Tracking event timeline' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Linked cases' })).toBeVisible();
  await expect(page.getByText(`Queue triage summary ${id}`)).toBeVisible();
});
