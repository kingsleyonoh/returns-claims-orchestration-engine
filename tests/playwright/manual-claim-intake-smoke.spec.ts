import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const suffix = () => `${Date.now()}-${Math.random().toString(16).slice(2)}`;

async function register(page, prefix: string) {
  const id = suffix();
  await page.goto(`${baseUrl}/register`);
  await page.getByLabel('Tenant slug').fill(`${prefix}-${id}`);
  await page.getByLabel('Display name', { exact: true }).fill(`${prefix} Tenant ${id}`);
  await page.getByLabel('Admin email').fill(`${prefix}-${id}@example.test`);
  await page.getByLabel('Admin display name').fill(`${prefix} Admin`);
  await page.getByLabel('Default currency').fill('GBP');
  await page.getByRole('button', { name: 'Create tenant' }).click();
  await expect(page.getByText('Tenant registered')).toBeVisible();
  return id;
}

test('manual claim intake smoke creates a claim through the UI', async ({ page }) => {
  const id = await register(page, 'claim-smoke');
  await page.goto(`${baseUrl}/claims/new`);
  await expect(page.getByRole('heading', { name: 'New claim' })).toBeVisible();
  await page.locator('select[name="carrier"]').selectOption('dhl');
  await page.getByLabel('Tracking number').fill(`SMOKE-CLAIM-${id}`);
  await page.getByLabel('Order reference').fill(`SMOKE-ORDER-${id}`);
  await page.locator('select[name="caseType"]').selectOption('delivery_exception');
  await page.locator('select[name="priority"]').selectOption('urgent');
  await page.getByLabel('Customer summary').fill('Playwright smoke manual intake claim');
  await page.getByRole('button', { name: 'Create claim' }).click();

  await expect(page.getByRole('heading', { name: 'Claim Detail' })).toBeVisible();
  await expect(page.getByText('Playwright smoke manual intake claim', { exact: true })).toBeVisible();
  await expect(page).toHaveURL(/\/claims\/[0-9a-f-]+/);
});

test('manual claim intake smoke requires a tenant session', async ({ page }) => {
  await page.goto(`${baseUrl}/claims/new`);
  await expect(page.getByText('AUTHENTICATION_REQUIRED')).toBeVisible();
});
