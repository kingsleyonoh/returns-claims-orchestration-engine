import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const suffix = () => `${Date.now()}-${Math.random().toString(16).slice(2)}`;

async function registerAndCreateClaim(page) {
  const id = suffix();
  await page.goto(`${baseUrl}/register`);
  await page.getByLabel('Tenant slug').fill(`export-smoke-${id}`);
  await page.getByLabel('Display name', { exact: true }).fill(`Export Smoke ${id}`);
  await page.getByLabel('Admin email').fill(`export-smoke-${id}@example.test`);
  await page.getByLabel('Admin display name').fill('Export Smoke Admin');
  await page.getByLabel('Default currency').fill('GBP');
  await page.getByRole('button', { name: 'Create tenant' }).click();
  await expect(page.getByText('Tenant registered')).toBeVisible();

  await page.goto(`${baseUrl}/claims/new`);
  await page.locator('select[name="carrier"]').selectOption('dhl');
  await page.getByLabel('Tracking number').fill(`SMOKE-EXPORT-${id}`);
  await page.locator('select[name="caseType"]').selectOption('return_request');
  await page.getByLabel('Customer summary').fill('Playwright smoke export generation claim');
  await page.getByRole('button', { name: 'Create claim' }).click();
  await expect(page.getByRole('heading', { name: 'Claim Detail' })).toBeVisible();
  return id;
}

test('export generation smoke creates downloadable carrier packet from claim detail', async ({ page }) => {
  const id = await registerAndCreateClaim(page);
  await page.locator('select[name="format"]').selectOption('json');
  await page.getByRole('button', { name: 'Generate export' }).click();

  await expect(page.getByText('Carrier export generated')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'json:generated' })).toBeVisible();
  await page.getByRole('link', { name: 'Open Export Center' }).click();
  await expect(page.getByRole('heading', { name: 'Export Center' })).toBeVisible();
  await expect(page.getByText(`SMOKE-EXPORT-${id}`)).toBeVisible();
});

test('export generation smoke protects export center without a tenant session', async ({ page }) => {
  await page.goto(`${baseUrl}/exports`);
  await expect(page.getByText('AUTHENTICATION_REQUIRED').or(page.getByText('Authentication required'))).toBeVisible();
});
