import test from 'node:test';
import assert from 'node:assert/strict';

import { DashboardClient } from '../api/dashboardClient.ts';
import {
  computeCanonicalBulkHash,
  executeOfJ3BulkAction,
  prepareOfJ3BulkBatch,
} from '../api/bulkPayrollWorkflow.ts';

test('OF-J3 bulk workflow fails closed when auth context or inputs are missing', async () => {
  const sampleItems = [
    {
      itemId: 'EMP-1',
      creditorName: 'Amina Al Mansoori',
      creditorIban: 'AE070331234567890123456',
      amount: 12000,
      currency: 'AED',
    },
  ];
  await assert.rejects(
    () => computeCanonicalBulkHash('CSV', '', sampleItems),
    /Batch reference and at least one payment item are required/
  );
  await assert.rejects(
    () =>
      prepareOfJ3BulkBatch('', 'tok', {
        consentId: 'c-1',
        batchReference: 'B-1',
        fileFormat: 'CSV',
        items: sampleItems,
      }),
    /VITE_API_BASE_URL is required/
  );
  await assert.rejects(
    () =>
      prepareOfJ3BulkBatch('https://api.example', '', {
        consentId: 'c-1',
        batchReference: 'B-1',
        fileFormat: 'CSV',
        items: sampleItems,
      }),
    /OIDC access token is required/
  );
  await assert.rejects(
    () =>
      prepareOfJ3BulkBatch('https://api.example', 'tok', {
        consentId: '',
        batchReference: 'B-1',
        fileFormat: 'CSV',
        items: sampleItems,
      }),
    /Consent ID, batch reference, and at least one payment item are required/
  );
  await assert.rejects(
    () =>
      prepareOfJ3BulkBatch('https://api.example', 'tok', {
        consentId: 'c-1',
        batchReference: 'B-1',
        fileFormat: 'CSV',
        items: [
          {
            itemId: 'EMP-1',
            creditorName: 'Amina Al Mansoori',
            creditorIban: 'AE070331234567890123456',
            amount: 0,
            currency: 'AED',
          },
        ],
      }),
    /Every bulk payment item amount must be positive/
  );
  await assert.rejects(
    () => executeOfJ3BulkAction('https://api.example', 'tok', 'approve', 'c-1', ''),
    /batchId is required/
  );
  await assert.rejects(
    () => executeOfJ3BulkAction('https://api.example', 'tok', 'execute', '', 'bulk-1'),
    /consentId is required/
  );
});

test('DashboardClient and OF-J3 workflows cover prepare, CoP check, dual approval, execute, reconcile, and list', async () => {
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url: String(url), method: init.method, headers: init.headers, body: init.body });
    const target = String(url);
    if (target.endsWith('/open-banking/v3.1/bulk/batches') && init.method === 'POST') {
      return new Response(
        JSON.stringify({ batchId: 'bulk-1', consentId: 'c-j3', status: 'PREPARED', approverIds: [] }),
        { status: 201, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/cop-check')) {
      return new Response(
        JSON.stringify({ batchId: 'bulk-1', consentId: 'c-j3', status: 'COP_VERIFIED', approverIds: [] }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/approvals')) {
      return new Response(
        JSON.stringify({
          batchId: 'bulk-1',
          consentId: 'c-j3',
          status: 'COP_VERIFIED',
          approverIds: ['ops-1', 'ops-2'],
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/execute')) {
      return new Response(
        JSON.stringify({ batchId: 'bulk-1', consentId: 'c-j3', status: 'EXECUTED', totalAmount: 12000 }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/reconciliation')) {
      return new Response(
        JSON.stringify({ batchId: 'bulk-1', consentId: 'c-j3', status: 'EXECUTED', items: [{ reconciliationStatus: 'SETTLED' }] }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (target.endsWith('/open-banking/v3.1/bulk/batches') && init.method === 'GET') {
      return new Response(JSON.stringify({ items: [{ batchId: 'bulk-1' }], count: 1 }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    return new Response(JSON.stringify({ code: 'NOT_FOUND', message: 'unexpected' }), { status: 404 });
  };

  try {
    const items = [
      {
        itemId: 'EMP-1',
        creditorName: 'Amina Al Mansoori',
        creditorIban: 'ae07 0331 2345 6789 0123 456',
        amount: 12000,
        currency: 'aed',
      },
    ];
    const computedHash = await computeCanonicalBulkHash('PAIN_001', 'PAYROLL-1', items);
    assert.equal(computedHash.length, 64);

    const prepared = await prepareOfJ3BulkBatch('https://opf-v4.xbank.test', 'jwt-j3', {
      consentId: 'c-j3',
      batchReference: 'PAYROLL-1',
      fileFormat: 'PAIN_001',
      items,
      idempotencyKey: 'idem-j3-1',
    });
    assert.equal(prepared.status, 'PREPARED');

    const withExplicitHash = await prepareOfJ3BulkBatch('https://opf-v4.xbank.test', 'jwt-j3', {
      consentId: 'c-j3',
      batchReference: 'PAYROLL-1',
      fileFormat: 'CSV',
      declaredFileHash: computedHash,
      items: [{ itemId: 'E-2', creditorName: 'DEWA', creditorIban: 'AE490339876543210987654', amount: 100, currency: '' }],
    });
    assert.equal(withExplicitHash.batchId, 'bulk-1');

    const copChecked = await executeOfJ3BulkAction('https://opf-v4.xbank.test', 'jwt-j3', 'cop-check', 'c-j3', 'bulk-1');
    assert.equal(copChecked.status, 'COP_VERIFIED');

    const approved = await executeOfJ3BulkAction('https://opf-v4.xbank.test', 'jwt-j3', 'approve', 'c-j3', 'bulk-1');
    assert.equal(approved.approverIds.length, 2);

    const executed = await executeOfJ3BulkAction('https://opf-v4.xbank.test', 'jwt-j3', 'execute', 'c-j3', 'bulk-1');
    assert.equal(executed.status, 'EXECUTED');

    const reconciled = await executeOfJ3BulkAction('https://opf-v4.xbank.test', 'jwt-j3', 'reconcile', 'c-j3', 'bulk-1');
    assert.equal(reconciled.items[0].reconciliationStatus, 'SETTLED');

    const client = new DashboardClient('https://opf-v4.xbank.test', 'jwt-j3');
    const listed = await client.listBulkBatches('c-j3');
    assert.equal(listed.count, 1);

    const prepareCall = calls.find((c) => c.url.endsWith('/open-banking/v3.1/bulk/batches') && c.method === 'POST');
    assert.equal(prepareCall.headers.get('X-Consent-ID'), 'c-j3');
    assert.equal(prepareCall.headers.get('Idempotency-Key'), 'idem-j3-1');
  } finally {
    globalThis.fetch = originalFetch;
  }
});
