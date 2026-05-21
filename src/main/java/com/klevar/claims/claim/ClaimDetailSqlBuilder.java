package com.klevar.claims.claim;

final class ClaimDetailSqlBuilder {

    String build(int firstPaintLimit) {
        return rootClaim() + evidenceRows(firstPaintLimit) + actionRows(firstPaintLimit) + exportRows(firstPaintLimit)
                + auditEvents(firstPaintLimit) + shipmentEventRows(firstPaintLimit) + selectDetail();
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

    private static String evidenceRows(int limit) {
        return """
                evidence_source as (
                    select e.*, row_number() over (order by e.created_at asc) as rn,
                           count(*) over () as total_count
                    from evidence_items e
                    join root_claim rc on e.tenant_id = rc.tenant_id and e.case_id = rc.id
                ),
                evidence_rows as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', id, 'tenantId', tenant_id, 'caseId', case_id,
                        'evidenceType', evidence_type, 'title', title, 'storageRef', storage_ref,
                        'contentHash', content_hash, 'capturedAt', captured_at, 'payload', payload,
                        'createdAt', created_at, 'updatedAt', updated_at
                    ) order by created_at asc) filter (where rn <= %1$d), '[]'::jsonb) as items,
                    coalesce(jsonb_agg(distinct evidence_type), '[]'::jsonb) as evidence_types,
                    coalesce(max(total_count), 0) as total_count
                    from evidence_source
                ),
                """.formatted(limit);
    }

    private static String actionRows(int limit) {
        return """
                action_source as (
                    select a.*, row_number() over (order by a.created_at asc) as rn,
                           count(*) over () as total_count
                    from resolution_actions a
                    join root_claim rc on a.tenant_id = rc.tenant_id and a.case_id = rc.id
                ),
                action_rows as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', id, 'tenantId', tenant_id, 'caseId', case_id,
                        'actionType', action_type, 'status', status, 'idempotencyKey', idempotency_key,
                        'payload', payload, 'result', result, 'runAfter', run_after,
                        'createdAt', created_at, 'updatedAt', updated_at
                    ) order by created_at asc) filter (where rn <= %1$d), '[]'::jsonb) as items,
                    coalesce(max(total_count), 0) as total_count
                    from action_source
                ),
                """.formatted(limit);
    }

    private static String exportRows(int limit) {
        return """
                export_source as (
                    select x.*, row_number() over (order by x.created_at asc) as rn,
                           count(*) over () as total_count
                    from carrier_exports x
                    join root_claim rc on x.tenant_id = rc.tenant_id and x.case_id = rc.id
                ),
                export_rows as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', id, 'tenantId', tenant_id, 'caseId', case_id,
                        'carrier', carrier, 'format', format, 'status', status,
                        'filePath', file_path, 'payloadSnapshot', payload_snapshot,
                        'submittedAt', submitted_at, 'failureReason', failure_reason,
                        'createdAt', created_at, 'updatedAt', updated_at
                    ) order by created_at asc) filter (where rn <= %1$d), '[]'::jsonb) as items,
                    coalesce(max(total_count), 0) as total_count
                    from export_source
                ),
                """.formatted(limit);
    }

    private static String auditEvents(int limit) {
        return """
                audit_source as (
                    select al.*, row_number() over (order by al.created_at desc) as rn,
                           count(*) over () as total_count
                    from audit_log al
                    join root_claim rc on al.tenant_id = rc.tenant_id and al.entity_id = rc.id
                    where al.entity_type = 'claim_case'
                ),
                audit_events as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', id, 'type', 'audit', 'action', action,
                        'occurredAt', created_at, 'payload', coalesce(after_state, '{}'::jsonb)
                    ) order by created_at desc) filter (where rn <= %1$d), '[]'::jsonb) as items,
                    coalesce(max(total_count), 0) as total_count
                    from audit_source
                ),
                """.formatted(limit);
    }

    private static String shipmentEventRows(int limit) {
        return """
                shipment_event_source as (
                    select se.*, row_number() over (order by se.occurred_at desc, se.created_at desc) as rn,
                           count(*) over () as total_count
                    from shipment_events se
                    join root_claim rc on se.tenant_id = rc.tenant_id and se.shipment_id = rc.shipment_id
                ),
                shipment_event_rows as (
                    select coalesce(jsonb_agg(jsonb_build_object(
                        'id', id, 'type', 'shipment_event', 'action', status,
                        'occurredAt', occurred_at, 'payload', payload
                    ) order by occurred_at desc, created_at desc) filter (where rn <= %1$d), '[]'::jsonb) as items,
                    coalesce(max(total_count), 0) as total_count
                    from shipment_event_source
                )
                """.formatted(limit);
    }

    private static String selectDetail() {
        return """
                select rc.id, rc.tenant_id, rc.shipment_id, rc.claim_number, rc.case_type, rc.status, rc.priority,
                       rc.owner_user_id, rc.carrier_deadline_at, rc.customer_deadline_at, rc.estimated_amount,
                       rc.refund_amount, rc.reimbursement_amount, rc.currency, rc.summary, rc.classification::text,
                       rc.resolution_summary, rc.created_at, rc.updated_at, rc.carrier,
                       evidence_rows.items::text as evidence_items,
                       evidence_rows.evidence_types::text as evidence_types,
                       evidence_rows.total_count as evidence_total_count,
                       action_rows.items::text as actions,
                       action_rows.total_count as actions_total_count,
                       export_rows.items::text as exports,
                       export_rows.total_count as exports_total_count,
                       audit_events.items::text as audit_events,
                       audit_events.total_count as audit_total_count,
                       shipment_event_rows.items::text as shipment_events,
                       shipment_event_rows.total_count as shipment_events_total_count
                from root_claim rc
                cross join evidence_rows
                cross join action_rows
                cross join export_rows
                cross join audit_events
                cross join shipment_event_rows
                """;
    }
}
