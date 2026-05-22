import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const suffix = `${Date.now()}-${Math.floor(Math.random() * 10000)}`;

test('batch 012 first-run registration opens tenant admin settings pages', async ({ page }) => {
  await page.goto(`${baseUrl}/register`);
  await page.getByLabel('Tenant slug').fill(`e2e-admin-${suffix}`);
  await page.getByRole('textbox', { name: 'Display name', exact: true }).fill('E2E Admin Tenant');
  await page.getByLabel('Legal name').fill('E2E Admin Tenant Legal');
  await page.getByLabel('Admin email').fill(`admin-${suffix}@e2e.example`);
  await page.getByRole('textbox', { name: 'Admin display name', exact: true }).fill('E2E Admin');
  await page.getByLabel('Timezone').fill('Europe/London');
  await page.getByLabel('Default currency').fill('GBP');
  await page.getByRole('button', { name: 'Create tenant' }).click();

  await expect(page.getByRole('heading', { name: 'Tenant registered' })).toBeVisible();
  await expect(page.locator('code')).toContainText(/^rce_/);
  await expect(page.getByRole('link', { name: 'Continue to integration settings' })).toHaveAttribute('href', '/settings/integrations');
  await page.getByRole('link', { name: 'Continue to integration settings' }).click();
  await expect(page.getByRole('heading', { name: 'Integration settings' })).toBeVisible();
  await expect(page.getByText('Delivery Gateway')).toBeVisible();

  await page.goto(`${baseUrl}/settings`);
  await expect(page.getByRole('heading', { name: 'Tenant settings' })).toBeVisible();
  await expect(page.getByRole('textbox', { name: 'Display name', exact: true })).toHaveValue('E2E Admin Tenant');

  await page.goto(`${baseUrl}/settings/users`);
  await expect(page.getByRole('heading', { name: 'User management' })).toBeVisible();
  await expect(page.getByText(`admin-${suffix}@e2e.example`)).toBeVisible();

  await page.goto(`${baseUrl}/settings/carriers`);
  await expect(page.getByRole('heading', { name: 'Carrier accounts' })).toBeVisible();
  await expect(page.getByText('DHL default policy')).toBeVisible();
  await expect(page.getByText('Manual carrier default policy')).toBeVisible();
});
