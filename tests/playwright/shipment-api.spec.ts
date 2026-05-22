import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';

test('shipments API works through the running server', async ({ request }) => {
  const suffix = `${Date.now()}-${Math.random().toString(16).slice(2)}`;

  const registration = await request.post(`${baseUrl}/api/tenants/register`, {
    data: {
      slug: `shipment-e2e-${suffix}`,
      displayName: `Shipment E2E ${suffix}`,
      adminEmail: `admin-${suffix}@example.test`,
      adminDisplayName: 'Shipment E2E Admin',
      adminPasswordHash: 'encoded-password-placeholder'
    }
  });
  expect(registration.status()).toBe(201);
  const registrationBody = await registration.json();
  const apiKey = registrationBody.apiKey;
  expect(apiKey).toMatch(/^rce_/);

  const created = await request.post(`${baseUrl}/api/shipments`, {
    headers: { 'X-API-Key': apiKey },
    data: {
      carrier: 'DHL',
      trackingNumber: `E2E-${suffix}`,
      currentStatus: 'registered',
      recipientSnapshot: { name: 'E2E Recipient' },
      deliveryAddressSnapshot: { city: 'Berlin' },
      metadata: { source: 'playwright' }
    }
  });
  expect(created.status()).toBe(201);
  const createdBody = await created.json();
  expect(createdBody.carrier).toBe('dhl');
  expect(createdBody.trackingNumber).toBe(`E2E-${suffix}`);

  const listed = await request.get(`${baseUrl}/api/shipments`, { headers: { 'X-API-Key': apiKey } });
  expect(listed.status()).toBe(200);
  const listedBody = await listed.json();
  expect(listedBody.shipments.map((shipment: { id: string }) => shipment.id)).toContain(createdBody.id);

  const fetched = await request.get(`${baseUrl}/api/shipments/${createdBody.id}`, {
    headers: { 'X-API-Key': apiKey }
  });
  expect(fetched.status()).toBe(200);
  const fetchedBody = await fetched.json();
  expect(fetchedBody.metadata.source).toBe('playwright');

  const appended = await request.post(`${baseUrl}/api/shipments/${createdBody.id}/events`, {
    headers: { 'X-API-Key': apiKey },
    data: {
      sourceEventId: `event-${suffix}`,
      status: 'exception',
      occurredAt: '2026-05-19T10:00:00Z',
      payload: { detail: 'playwright exception' }
    }
  });
  expect(appended.status()).toBe(201);
  const appendedBody = await appended.json();
  expect(appendedBody.inserted).toBe(true);
  expect(appendedBody.status).toBe('exception');

  const events = await request.get(`${baseUrl}/api/shipments/${createdBody.id}/events`, {
    headers: { 'X-API-Key': apiKey }
  });
  expect(events.status()).toBe(200);
  const eventsBody = await events.json();
  expect(eventsBody.events).toHaveLength(1);
  expect(eventsBody.events[0].payload.detail).toBe('playwright exception');
});
