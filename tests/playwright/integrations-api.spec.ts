import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const slug = `pw-integrations-${Date.now()}`;

test('integration API endpoints are reachable over real HTTP', async ({ request }) => {
  const registration = await request.post(`${baseUrl}/api/tenants/register`, {
    data: {
      slug,
      displayName: `Playwright ${slug}`,
      legalName: `Legal ${slug}`,
      adminEmail: `admin-${slug}@example.com`,
      adminDisplayName: `Admin ${slug}`,
      adminPassword: 'placeholder-admin-password',
      source: 'playwright'
    }
  });
  expect(registration.status()).toBe(201);
  const registered = await registration.json();
  const headers = { 'X-API-Key': registered.apiKey as string };

  const list = await request.get(`${baseUrl}/api/integrations`, { headers });
  expect(list.status()).toBe(200);
  expect(await list.text()).toContain('delivery-gateway');

  const patch = await request.patch(`${baseUrl}/api/integrations/delivery-gateway`, {
    headers,
    data: { enabled: true, config: { mode: 'rest' } }
  });
  expect(patch.status()).toBe(200);
  expect((await patch.json()).config.mode).toBe('rest');

  const connectionTest = await request.post(`${baseUrl}/api/integrations/delivery-gateway/test`, { headers });
  expect(connectionTest.status()).toBe(200);
  expect((await connectionTest.json()).status).toBe('disabled');

  const backfill = await request.post(`${baseUrl}/api/integrations/delivery/backfill`, { headers });
  expect(backfill.status()).toBe(200);
  expect((await backfill.json()).processed).toBe(0);

});
