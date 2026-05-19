import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';

test('claims API creates, lists, fetches, and rejects invalid requests over real HTTP', async ({ request }) => {
  const suffix = `${Date.now()}-${Math.random().toString(16).slice(2)}`;

  const registration = await request.post(`${baseUrl}/api/tenants/register`, {
    data: {
      slug: `claim-e2e-${suffix}`,
      displayName: `Claim E2E ${suffix}`,
      adminEmail: `admin-${suffix}@example.test`,
      adminDisplayName: 'Claim E2E Admin',
      adminPasswordHash: 'encoded-password-placeholder',
      defaultCurrency: 'GBP'
    }
  });
  expect(registration.status()).toBe(201);
  const registrationBody = await registration.json();
  const apiKey = registrationBody.apiKey;
  const users = await request.get(`${baseUrl}/api/users`, { headers: { 'X-API-Key': apiKey } });
  expect(users.status()).toBe(200);
  const ownerUserId = (await users.json()).users[0].id;

  const invalid = await request.post(`${baseUrl}/api/claims`, {
    headers: { 'X-API-Key': apiKey },
    data: { caseType: 'delivery_exception', summary: '', estimatedAmount: -1 }
  });
  expect(invalid.status()).toBe(400);
  expect((await invalid.json()).code).toBe('VALIDATION_FAILED');

  const created = await request.post(`${baseUrl}/api/claims`, {
    headers: { 'X-API-Key': apiKey },
    data: {
      caseType: 'delivery_exception',
      summary: 'E2E delivery exception needs owner and deadlines',
      priority: 'urgent',
      ownerUserId,
      carrierDeadlineAt: '2026-06-01T10:00:00Z',
      customerDeadlineAt: '2026-05-25T17:00:00Z',
      estimatedAmount: 100.25,
      refundAmount: 25.0,
      reimbursementAmount: 75.25,
      classification: { channel: 'playwright' }
    }
  });
  expect(created.status()).toBe(201);
  const createdBody = await created.json();
  expect(createdBody.claimNumber).toMatch(/^CLM-/);
  expect(createdBody.priority).toBe('urgent');
  expect(createdBody.ownerUserId).toBe(ownerUserId);
  expect(createdBody.currency).toBe('GBP');
  expect(createdBody.classification.channel).toBe('playwright');

  const listed = await request.get(`${baseUrl}/api/claims`, { headers: { 'X-API-Key': apiKey } });
  expect(listed.status()).toBe(200);
  const listedBody = await listed.json();
  expect(listedBody.claims.map((claim: { id: string }) => claim.id)).toContain(createdBody.id);

  const fetched = await request.get(`${baseUrl}/api/claims/${createdBody.id}`, {
    headers: { 'X-API-Key': apiKey }
  });
  expect(fetched.status()).toBe(200);
  const fetchedBody = await fetched.json();
  expect(fetchedBody.summary).toBe('E2E delivery exception needs owner and deadlines');

  const patched = await request.patch(`${baseUrl}/api/claims/${createdBody.id}`, {
    headers: { 'X-API-Key': apiKey },
    data: {
      summary: 'E2E claim was patched by operations',
      priority: 'high',
      classification: { channel: 'playwright', patched: true }
    }
  });
  expect(patched.status()).toBe(200);
  const patchedBody = await patched.json();
  expect(patchedBody.summary).toBe('E2E claim was patched by operations');
  expect(patchedBody.priority).toBe('high');
  expect(patchedBody.classification.patched).toBe(true);

  const assigned = await request.post(`${baseUrl}/api/claims/${createdBody.id}/assign`, {
    headers: { 'X-API-Key': apiKey },
    data: { ownerUserId }
  });
  expect(assigned.status()).toBe(200);
  expect((await assigned.json()).ownerUserId).toBe(ownerUserId);

  const transitioned = await request.post(`${baseUrl}/api/claims/${createdBody.id}/transition`, {
    headers: { 'X-API-Key': apiKey },
    data: { status: 'waiting_evidence' }
  });
  expect(transitioned.status()).toBe(200);
  expect((await transitioned.json()).status).toBe('waiting_evidence');

  const timeline = await request.get(`${baseUrl}/api/claims/${createdBody.id}/timeline`, {
    headers: { 'X-API-Key': apiKey }
  });
  expect(timeline.status()).toBe(200);
  const timelineBody = await timeline.json();
  expect(timelineBody.events.map((event: { action: string }) => event.action)).toContain('claim.updated');
  expect(timelineBody.events.map((event: { action: string }) => event.action)).toContain('claim.assigned');
  expect(timelineBody.events.map((event: { action: string }) => event.action)).toContain('claim.transitioned');

  const invalidTransition = await request.post(`${baseUrl}/api/claims/${createdBody.id}/transition`, {
    headers: { 'X-API-Key': apiKey },
    data: { status: 'approved' }
  });
  expect(invalidTransition.status()).toBe(400);
});
