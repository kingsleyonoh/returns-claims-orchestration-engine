import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const suffix = `${Date.now()}-${Math.floor(Math.random() * 10000)}`;

test('batch 011 user APIs work through the running server', async ({ request }) => {
  const registration = await request.post(`${baseUrl}/api/tenants/register`, {
    data: {
      slug: `e2e-users-${suffix}`,
      displayName: 'E2E Users Tenant',
      adminEmail: `admin-${suffix}@e2e.example`,
      adminDisplayName: 'E2E Admin'
    }
  });
  expect(registration.status()).toBe(201);
  const tenant = await registration.json();

  const created = await request.post(`${baseUrl}/api/users`, {
    headers: { 'X-API-Key': tenant.apiKey },
    data: { email: `agent-${suffix}@e2e.example`, displayName: 'E2E Agent', role: 'agent' }
  });
  expect(created.status()).toBe(201);
  const user = await created.json();
  expect(user.passwordHash).toBeUndefined();

  const listed = await request.get(`${baseUrl}/api/users`, { headers: { 'X-API-Key': tenant.apiKey } });
  expect(listed.status()).toBe(200);
  const body = await listed.json();
  expect(body.users.map((entry: { email: string }) => entry.email)).toContain(`agent-${suffix}@e2e.example`);

  const patched = await request.patch(`${baseUrl}/api/users/${user.id}`, {
    headers: { 'X-API-Key': tenant.apiKey },
    data: { displayName: 'E2E Manager', role: 'manager', active: false }
  });
  expect(patched.status()).toBe(200);
  await expect(patched).toBeOK();
  expect((await patched.json()).active).toBe(false);
});

test('batch 011 register shell renders base UI wiring', async ({ page }) => {
  await page.goto(`${baseUrl}/register`);
  await expect(page.getByRole('heading', { name: 'Create your tenant' })).toBeVisible();
  await expect(page.locator('html')).toHaveAttribute('data-theme', 'returns-claims');
  await expect(page.locator('body')).toHaveAttribute('hx-boost', 'true');
});
