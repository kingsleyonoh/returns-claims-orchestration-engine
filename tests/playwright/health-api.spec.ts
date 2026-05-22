import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';

test('health API is reachable over real HTTP without tenant credentials', async ({ request }) => {
  const response = await request.get(`${baseUrl}/api/health`);

  expect(response.status()).toBe(200);
  const body = await response.json();
  expect(body.status).toBe('UP');
  expect(body.application).toBe('returns-claims-orchestration-engine');
  expect(body.checks.application).toBe('UP');
  const text = JSON.stringify(body);
  expect(text).not.toContain('placeholder-api-key-pepper');
  expect(text).not.toContain('placeholder-session-secret');
});

test('health API rejects unsupported methods over real HTTP', async ({ request }) => {
  const response = await request.post(`${baseUrl}/api/health`);

  expect(response.status()).toBe(405);
});
