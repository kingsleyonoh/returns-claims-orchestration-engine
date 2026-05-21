import test from 'node:test';
import assert from 'node:assert/strict';
import { classifyBatchType } from '../dist/runtime.js';

const throughputAudit = {
  raw: '- [ ] [AUDIT] Verify ingest throughput reaches 50 tracking events/sec locally — PRD §10b',
  tag: '[AUDIT]',
  title: 'Verify ingest throughput reaches 50 tracking events/sec locally — PRD §10b',
  phase: 'Phase 5: Operations Hardening, Observability, and Release Readiness',
  checked: false
};

const phaseCloseoutAudit = {
  raw: '- [ ] [AUDIT] Phase 5 close-out — verify full PRD success criteria and coverage matrices are satisfied or intentionally marked Later — PRD §15',
  tag: '[AUDIT]',
  title: 'Phase 5 close-out — verify full PRD success criteria and coverage matrices are satisfied or intentionally marked Later — PRD §15',
  phase: 'Phase 5: Operations Hardening, Observability, and Release Readiness',
  checked: false
};

test('non-closeout acceptance audit items stay on the implementation route', () => {
  assert.equal(classifyBatchType([throughputAudit]), 'implement');
});

test('phase close-out audit items use the coverage audit route', () => {
  assert.equal(classifyBatchType([phaseCloseoutAudit]), 'audit');
});
