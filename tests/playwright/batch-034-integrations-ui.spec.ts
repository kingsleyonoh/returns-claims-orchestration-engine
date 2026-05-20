import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const suffix = `${Date.now()}-${Math.floor(Math.random() * 10000)}`;

test('batch 034 integration settings toggles tests and policy thresholds work in browser', async ({ page }) => {
  await page.goto(`${baseUrl}/register`);
  await page.getByLabel('Tenant slug').fill(`e2e-integrations-${suffix}`);
  await page.getByRole('textbox', { name: 'Display name', exact: true }).fill('E2E Integrations Tenant');
  await page.getByLabel('Legal name').fill('E2E Integrations Tenant Legal');
  await page.getByLabel('Admin email').fill(`integrations-${suffix}@e2e.example`);
  await page.getByRole('textbox', { name: 'Admin display name', exact: true }).fill('E2E Admin');
  await page.getByLabel('Timezone').fill('Europe/London');
  await page.getByLabel('Default currency').fill('GBP');
  await page.getByRole('button', { name: 'Create tenant' }).click();

  await page.getByRole('link', { name: 'Continue to integration settings' }).click();
  await expect(page.getByRole('heading', { name: 'Integration settings' })).toBeVisible();

  const deliveryGateway = page.locator('article').filter({ hasText: 'Delivery Gateway' });
  await deliveryGateway.getByLabel('Enable for this tenant').check();
  await deliveryGateway.getByLabel('Configuration JSON').fill('{"mode":"rest"}');
  await deliveryGateway.getByRole('button', { name: 'Save integration' }).click();
  await expect(deliveryGateway.getByText('tenant enabled')).toBeVisible();

  await deliveryGateway.getByRole('button', { name: 'Test connection' }).click();
  await expect(page.getByText('Delivery Gateway connection test: Runtime integration is disabled')).toBeVisible();

  await page.getByLabel('Auto-case creation window hours').fill('12');
  await page.getByLabel('Failed-attempt escalation threshold').fill('3');
  await page.getByLabel('Carrier deadline warning hours').fill('48');
  await page.getByLabel('Stale-case escalation hours').fill('96');
  await page.getByRole('button', { name: 'Save policy thresholds' }).click();
  await expect(page.getByLabel('Failed-attempt escalation threshold')).toHaveValue('3');
});
