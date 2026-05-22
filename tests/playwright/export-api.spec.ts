import { expect, test } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';

test('carrier export endpoints list, download, and update status over real HTTP', async ({ request }) => {
  const suffix = `${Date.now()}-${Math.random().toString(16).slice(2)}`;

  const registration = await request.post(`${baseUrl}/api/tenants/register`, {
    data: {
      slug: `export-e2e-${suffix}`,
      displayName: `Export E2E ${suffix}`,
      adminEmail: `export-${suffix}@example.test`,
      adminDisplayName: 'Export E2E Admin',
      adminPasswordHash: 'encoded-password-placeholder',
      defaultCurrency: 'GBP'
    }
  });
  expect(registration.status()).toBe(201);
  const apiKey = (await registration.json()).apiKey;

  const shipment = await request.post(`${baseUrl}/api/shipments`, {
    headers: { 'X-API-Key': apiKey },
    data: { carrier: 'dhl', trackingNumber: `EXPORT-E2E-${suffix}`, currentStatus: 'returned' }
  });
  expect(shipment.status()).toBe(201);
  const shipmentId = (await shipment.json()).id;

  const claim = await request.post(`${baseUrl}/api/claims`, {
    headers: { 'X-API-Key': apiKey },
    data: {
      shipmentId,
      caseType: 'return_request',
      summary: 'E2E carrier export packet case',
      classification: { reason: 'returned damaged' },
      refundAmount: 12.34
    }
  });
  expect(claim.status()).toBe(201);
  const claimId = (await claim.json()).id;

  const created = await request.post(`${baseUrl}/api/claims/${claimId}/exports`, {
    headers: { 'X-API-Key': apiKey },
    data: { format: 'csv' }
  });
  expect(created.status()).toBe(201);
  const exportBody = await created.json();
  expect(exportBody.status).toBe('generated');
  expect(exportBody.payloadSnapshot.claim.summary).toBe('E2E carrier export packet case');

  const listed = await request.get(`${baseUrl}/api/claims/${claimId}/exports`, {
    headers: { 'X-API-Key': apiKey }
  });
  expect(listed.status()).toBe(200);
  expect((await listed.json()).exports.map((item: { id: string }) => item.id)).toContain(exportBody.id);

  const unauthenticatedDownload = await request.get(`${baseUrl}/api/exports/${exportBody.id}/download`);
  expect(unauthenticatedDownload.status()).toBe(401);

  const download = await request.get(`${baseUrl}/api/exports/${exportBody.id}/download`, {
    headers: { 'X-API-Key': apiKey }
  });
  expect(download.status()).toBe(200);
  expect(download.headers()['content-disposition']).toContain(`${exportBody.id}.csv`);
  expect(await download.text()).toContain('E2E carrier export packet case');

  const submitted = await request.patch(`${baseUrl}/api/exports/${exportBody.id}/status`, {
    headers: { 'X-API-Key': apiKey },
    data: { status: 'submitted' }
  });
  expect(submitted.status()).toBe(200);
  const submittedBody = await submitted.json();
  expect(submittedBody.status).toBe('submitted');
  expect(submittedBody.submittedAt).toBeTruthy();

  const invalid = await request.patch(`${baseUrl}/api/exports/${exportBody.id}/status`, {
    headers: { 'X-API-Key': apiKey },
    data: { status: 'queued' }
  });
  expect(invalid.status()).toBe(400);
});
