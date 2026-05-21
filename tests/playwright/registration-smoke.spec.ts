import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const suffix = () => `${Date.now()}-${Math.random().toString(16).slice(2)}`;

test('registration smoke creates tenant session from the browser form', async ({ page }) => {
  const id = suffix();
  await page.goto(`${baseUrl}/register`);
  await page.getByLabel('Tenant slug').fill(`ui-reg-${id}`);
  await page.getByLabel('Display name', { exact: true }).fill(`UI Registration ${id}`);
  await page.getByLabel('Admin email').fill(`admin-reg-${id}@example.test`);
  await page.getByLabel('Admin display name').fill('UI Registration Admin');
  await page.getByLabel('Default currency').fill('GBP');
  await page.getByRole('button', { name: 'Create tenant' }).click();

  await expect(page.getByText('Tenant registered')).toBeVisible();
  await expect(page.getByText(`UI Registration ${id}`)).toBeVisible();
  await page.goto(`${baseUrl}/app/dashboard`);
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
});

test('registration smoke surfaces validation errors for missing required fields', async ({ page }) => {
  await page.goto(`${baseUrl}/register`);
  await page.getByRole('button', { name: 'Create tenant' }).click();

  await expect(page.getByText('Registration could not be completed')).toBeVisible();
  await expect(page.getByText('Tenant slug is required')).toBeVisible();
});
