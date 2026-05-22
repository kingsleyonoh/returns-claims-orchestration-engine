import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';

test('tenant API registration, profile lookup, and API-key rotation work over real HTTP', async ({ request }) => {
  const slug = `e2e-${Date.now()}`;

  const register = await request.post(`${baseUrl}/api/tenants/register`, {
    data: {
      slug,
      displayName: `E2E Tenant ${slug}`,
      adminEmail: `admin-${slug}@example.com`,
      adminDisplayName: 'E2E Admin',
      adminPasswordHash: 'encoded-password-placeholder'
    }
  });
  expect(register.status()).toBe(201);
  const registrationBody = await register.json();
  expect(registrationBody.slug).toBe(slug);
  expect(registrationBody.apiKey).toMatch(/^rce_/);

  const missingKey = await request.get(`${baseUrl}/api/tenants/me`);
  expect(missingKey.status()).toBe(401);
  expect((await missingKey.json()).code).toBe('AUTHENTICATION_REQUIRED');

  const me = await request.get(`${baseUrl}/api/tenants/me`, {
    headers: { 'X-API-Key': registrationBody.apiKey }
  });
  expect(me.status()).toBe(200);
  const meBody = await me.json();
  expect(meBody.slug).toBe(slug);
  expect(meBody.apiKey).toBeUndefined();
  expect(meBody.apiKeyHash).toBeUndefined();

  const rotate = await request.post(`${baseUrl}/api/api-keys/rotate`, {
    headers: { 'X-API-Key': registrationBody.apiKey }
  });
  expect(rotate.status()).toBe(200);
  const rotateBody = await rotate.json();
  expect(rotateBody.apiKey).toMatch(/^rce_/);
  expect(rotateBody.apiKey).not.toBe(registrationBody.apiKey);

  const oldKey = await request.get(`${baseUrl}/api/tenants/me`, {
    headers: { 'X-API-Key': registrationBody.apiKey }
  });
  expect(oldKey.status()).toBe(401);

  const newKey = await request.get(`${baseUrl}/api/tenants/me`, {
    headers: { 'X-API-Key': rotateBody.apiKey }
  });
  expect(newKey.status()).toBe(200);
  expect((await newKey.json()).slug).toBe(slug);
});
