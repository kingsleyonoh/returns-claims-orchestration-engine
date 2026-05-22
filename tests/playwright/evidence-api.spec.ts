import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';

test('evidence API stores files and reports policy completeness over real HTTP', async ({ request }) => {
  const suffix = `${Date.now()}-${Math.random().toString(16).slice(2)}`;

  const registration = await request.post(`${baseUrl}/api/tenants/register`, {
    data: {
      slug: `evidence-e2e-${suffix}`,
      displayName: `Evidence E2E ${suffix}`,
      adminEmail: `evidence-${suffix}@example.test`,
      adminDisplayName: 'Evidence E2E Admin',
      adminPasswordHash: 'encoded-password-placeholder',
      defaultCurrency: 'GBP'
    }
  });
  expect(registration.status()).toBe(201);
  const apiKey = (await registration.json()).apiKey;

  const shipment = await request.post(`${baseUrl}/api/shipments`, {
    headers: { 'X-API-Key': apiKey },
    data: { carrier: 'dhl', trackingNumber: `EVID-E2E-${suffix}`, currentStatus: 'exception' }
  });
  expect(shipment.status()).toBe(201);
  const shipmentId = (await shipment.json()).id;

  const claim = await request.post(`${baseUrl}/api/claims`, {
    headers: { 'X-API-Key': apiKey },
    data: { shipmentId, caseType: 'delivery_exception', summary: 'E2E evidence completeness case' }
  });
  expect(claim.status()).toBe(201);
  const claimId = (await claim.json()).id;

  const unauthenticated = await request.get(`${baseUrl}/api/claims/${claimId}/evidence`);
  expect(unauthenticated.status()).toBe(401);

  const invalid = await request.post(`${baseUrl}/api/claims/${claimId}/evidence`, {
    headers: { 'X-API-Key': apiKey },
    data: { evidenceType: '', title: '' }
  });
  expect(invalid.status()).toBe(400);

  const spoofedFile = await request.post(`${baseUrl}/api/claims/${claimId}/evidence`, {
    headers: { 'X-API-Key': apiKey },
    data: {
      evidenceType: 'customer_message',
      title: 'Spoofed file descriptor',
      payload: { _file: { fileName: 'fake.pdf', storageProvider: 'local', byteSize: 1 } }
    }
  });
  expect(spoofedFile.status()).toBe(400);

  const unsupportedFile = await request.post(`${baseUrl}/api/claims/${claimId}/evidence`, {
    headers: { 'X-API-Key': apiKey },
    data: {
      evidenceType: 'customer_message',
      title: 'Unsupported file type',
      fileName: 'payload.exe',
      contentType: 'application/x-msdownload',
      contentBase64: Buffer.from('binary').toString('base64')
    }
  });
  expect(unsupportedFile.status()).toBe(400);

  const created = await request.post(`${baseUrl}/api/claims/${claimId}/evidence`, {
    headers: { 'X-API-Key': apiKey },
    data: {
      evidenceType: 'customer_message',
      title: 'Customer message transcript',
      payload: { channel: 'email' },
      fileName: 'customer-message.txt',
      contentType: 'text/plain',
      contentBase64: Buffer.from('customer explained the delivery issue').toString('base64')
    }
  });
  expect(created.status()).toBe(201);
  const createdBody = await created.json();
  expect(createdBody.storageRef).toMatch(/^local:\/\/evidence\//);
  expect(createdBody.contentHash).toMatch(/^[a-f0-9]{64}$/);

  const listed = await request.get(`${baseUrl}/api/claims/${claimId}/evidence`, {
    headers: { 'X-API-Key': apiKey }
  });
  expect(listed.status()).toBe(200);
  const listedBody = await listed.json();
  expect(listedBody.checklist.requiredEvidenceTypes).toEqual([
    'tracking_history',
    'customer_message',
    'carrier_exception_notice'
  ]);
  expect(listedBody.completeness).toEqual({ requiredCount: 3, attachedRequiredCount: 1, score: 33 });

  const detail = await request.get(`${baseUrl}/api/evidence/${createdBody.id}`, {
    headers: { 'X-API-Key': apiKey }
  });
  expect(detail.status()).toBe(200);
  const detailBody = await detail.json();
  expect(detailBody.payload.channel).toBe('email');
  expect(detailBody.file.storageProvider).toBe('local');
});
