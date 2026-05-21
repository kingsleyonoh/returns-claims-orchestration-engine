package com.klevar.claims.claim;

final class ClaimDetailSqlBuilder {

    String build() {
        return rootClaim() + evidenceRows() + actionRows() + exportRows()
                + auditEvents() + shipmentEventRows() + selectDetail();
    }

    private static String rootClaim() {
        return """
                with root_claim as materialized (
                    select c.id, c.tenant_id, c.shipment_id, c.claim_number, c.case_type, c.status, c.priority,
                           c.owner_user_id, c.carrier_deadline_at, c.customer_deadline_at, c.estimated_amount,
                           c.refund_amount, c.reimbursement_amount, c.currency, c.summary, c.classification,
                           c.resolution_summary, c.created_at, c.updated_at, coalesce(s.carrier, 'manual') as carrier
                    from claim_cases c
                    left join shipments s on s.tenant_id = c.tenant_id and s.id = c.shipment_id
                    where c.tenant_id = ? and c.id = ?
                ),
                """;
    }

    private static String evidenceRows() {
        return """
                evidence_rows as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', e.id, 'tenantId', e.tenant_id, 'caseId', e.case_id,
                        'evidenceType', e.evidence_type, 'title', e.title, 'storageRef', e.storage_ref,
                        'contentHash', e.content_hash, 'capturedAt', e.captured_at, 'payload', e.payload,
                        'createdAt', e.created_at, 'updatedAt', e.updated_at
                    ) order by e.created_at asc), '[]'::jsonb) as items
                    from evidence_items e
                    join root_claim rc on e.tenant_id = rc.tenant_id and e.case_id = rc.id
                ),
                """;
    }

    private static String actionRows() {
        return """
                action_rows as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', a.id, 'tenantId', a.tenant_id, 'caseId', a.case_id,
                        'actionType', a.action_type, 'status', a.status, 'idempotencyKey', a.idempotency_key,
                        'payload', a.payload, 'result', a.result, 'runAfter', a.run_after,
                        'createdAt', a.created_at, 'updatedAt', a.updated_at
                    ) order by a.created_at asc), '[]'::jsonb) as items
                    from resolution_actions a
                    join root_claim rc on a.tenant_id = rc.tenant_id and a.case_id = rc.id
                ),
                """;
    }

    private static String exportRows() {
        return """
                export_rows as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', x.id, 'tenantId', x.tenant_id, 'caseId', x.case_id,
                        'carrier', x.carrier, 'format', x.format, 'status', x.status,
                        'filePath', x.file_path, 'payloadSnapshot', x.payload_snapshot,
                        'submittedAt', x.submitted_at, 'failureReason', x.failure_reason,
                        'createdAt', x.created_at, 'updatedAt', x.updated_at
                    ) order by x.created_at asc), '[]'::jsonb) as items
                    from carrier_exports x
                    join root_claim rc on x.tenant_id = rc.tenant_id and x.case_id = rc.id
                ),
                """;
    }

    private static String auditEvents() {
        return """
                audit_events as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', al.id, 'type', 'audit', 'action', al.action,
                        'occurredAt', al.created_at, 'payload', coalesce(al.after_state, '{}'::jsonb)
                    ) order by al.created_at desc), '[]'::jsonb) as items
                    from audit_log al
                    join root_claim rc on al.tenant_id = rc.tenant_id and al.entity_id = rc.id
                    where al.entity_type = 'claim_case'
                ),
                """;
    }

    private static String shipmentEventRows() {
        return """
                shipment_event_rows as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', se.id, 'type', 'shipment_event', 'action', se.status,
                        'occurredAt', se.occurred_at, 'payload', se.payload
                    ) order by se.occurred_at desc, se.created_at desc), '[]'::jsonb) as items
                    from shipment_events se
                    join root_claim rc on se.tenant_id = rc.tenant_id and se.shipment_id = rc.shipment_id
                )
                """;
    }

    private static String selectDetail() {
        return """
                select rc.id, rc.tenant_id, rc.shipment_id, rc.claim_number, rc.case_type, rc.status, rc.priority,
                       rc.owner_user_id, rc.carrier_deadline_at, rc.customer_deadline_at, rc.estimated_amount,
                       rc.refund_amount, rc.reimbursement_amount, rc.currency, rc.summary, rc.classification::text,
                       rc.resolution_summary, rc.created_at, rc.updated_at, rc.carrier,
                       evidence_rows.items::text as evidence_items, action_rows.items::text as actions,
                       export_rows.items::text as exports, audit_events.items::text as audit_events,
                       shipment_event_rows.items::text as shipment_events
                from root_claim rc
                cross join evidence_rows
                cross join action_rows
                cross join export_rows
                cross join audit_events
                cross join shipment_event_rows
                """;
    }
}
