import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const suffix = () => `${Date.now()}-${Math.random().toString(16).slice(2)}`;

test('manual claim intake form creates a shipment-backed claim', async ({ page }) => {
  const id = suffix();
  await page.goto(`${baseUrl}/register`);
  await page.getByLabel('Tenant slug').fill(`ui-claim-${id}`);
  await page.getByLabel('Display name', { exact: true }).fill(`UI Claim ${id}`);
  await page.getByLabel('Admin email').fill(`admin-${id}@example.test`);
  await page.getByLabel('Admin display name').fill('UI Claim Admin');
  await page.getByLabel('Default currency').fill('GBP');
  await page.getByRole('button', { name: 'Create tenant' }).click();
  await expect(page.getByText('Tenant registered')).toBeVisible();

  await page.goto(`${baseUrl}/claims/new`);
  await expect(page.getByRole('heading', { name: 'New claim' })).toBeVisible();
  await page.locator('select[name="carrier"]').selectOption('dhl');
  await page.getByLabel('Tracking number').fill(`UI-TRACK-${id}`);
  await page.getByLabel('Order reference').fill(`UI-ORDER-${id}`);
  await page.locator('select[name="caseType"]').selectOption('delivery_exception');
  await page.locator('select[name="priority"]').selectOption('high');
  await page.locator('select[name="ownerUserId"]').selectOption({ index: 1 });
  await page.getByLabel('Customer summary').fill('Browser-created manual claim');
  await page.getByRole('button', { name: 'Create claim' }).click();

  await expect(page.getByRole('heading', { name: 'Claim Detail' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Claim Summary' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Evidence Checklist' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Action Queue' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Carrier Exports' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Audit Log' })).toBeVisible();
  await expect(page.getByText('Browser-created manual claim', { exact: true })).toBeVisible();
  await expect(page).toHaveURL(/\/claims\/[0-9a-f-]+/);

  await page.locator('select[name="format"]').selectOption('json');
  await page.getByRole('button', { name: 'Generate export' }).click();
  await expect(page.getByText('Carrier export generated')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'json:generated' })).toBeVisible();
  await page.getByRole('link', { name: 'Open Export Center' }).click();
  await expect(page.getByRole('heading', { name: 'Export Center' })).toBeVisible();
  await expect(page.getByText(`UI-TRACK-${id}`)).toBeVisible();
});
