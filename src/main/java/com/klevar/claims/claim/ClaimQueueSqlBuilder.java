package com.klevar.claims.claim;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.klevar.claims.claim.ClaimQueryService.ClaimQueueFilter;

final class ClaimQueueSqlBuilder {

    private final Clock clock;

    ClaimQueueSqlBuilder(Clock clock) {
        this.clock = clock;
    }

    SqlParts build(UUID tenantId, ClaimQueueFilter filter) {
        return build(tenantId, filter, null);
    }

    SqlParts build(UUID tenantId, ClaimQueueFilter filter, Integer limit) {
        List<Object> params = new ArrayList<>(List.of(tenantId));
        StringBuilder sql = new StringBuilder("""
                with filtered_claims as materialized (
                    select c.id, c.tenant_id, c.shipment_id, c.claim_number, c.case_type, c.status, c.priority,
                           c.owner_user_id, c.carrier_deadline_at, c.customer_deadline_at, c.summary, c.updated_at
                    from claim_cases c
                    where c.tenant_id = ?
                """);
        appendClaimFilters(sql, params, filter);
        appendCarrierExists(sql, params, filter.carrier());
        sql.append("""
                    order by coalesce(c.carrier_deadline_at, c.customer_deadline_at, c.updated_at) asc, c.updated_at desc
                )
                select c.id, c.shipment_id, c.claim_number, c.case_type, c.status, c.priority,
                       c.owner_user_id, u.display_name as owner_name, s.carrier, s.tracking_number,
                       c.carrier_deadline_at, c.customer_deadline_at, c.summary, c.updated_at,
                       count(*) over() as total_count
                from filtered_claims c
                left join tenant_users u on u.tenant_id = c.tenant_id and u.id = c.owner_user_id
                left join shipments s on s.tenant_id = c.tenant_id and s.id = c.shipment_id
                order by coalesce(c.carrier_deadline_at, c.customer_deadline_at, c.updated_at) asc, c.updated_at desc
                """);
        if (limit != null) {
            sql.append("limit ?\n");
            params.add(limit);
        }
        return new SqlParts(sql.toString(), params);
    }

    private void appendClaimFilters(StringBuilder sql, List<Object> params, ClaimQueueFilter filter) {
        append(sql, params, "c.status", filter.status());
        append(sql, params, "c.owner_user_id", filter.ownerUserId());
        append(sql, params, "c.priority", filter.priority());
        append(sql, params, "c.case_type", filter.caseType());
        append(sql, params, "c.shipment_id", filter.shipmentId());
        appendDeadline(sql, params, filter.deadline());
    }

    private static void appendCarrierExists(StringBuilder sql, List<Object> params, String carrier) {
        if (carrier == null || carrier.isBlank()) {
            return;
        }
        sql.append("""
                 and exists (
                     select 1
                     from shipments s_filter
                     where s_filter.tenant_id = c.tenant_id
                       and s_filter.id = c.shipment_id
                       and s_filter.carrier = ?
                 )
                """);
        params.add(carrier);
    }

    private static void append(StringBuilder sql, List<Object> params, String column, Object value) {
        if (value != null && !(value instanceof String text && text.isBlank())) {
            sql.append(" and ").append(column).append(" = ?\n");
            params.add(value);
        }
    }

    private void appendDeadline(StringBuilder sql, List<Object> params, String deadline) {
        if (deadline == null || deadline.isBlank()) {
            return;
        }
        if ("carrier".equals(deadline) || "customer".equals(deadline) || "no_deadline".equals(deadline)) {
            appendDeadlinePresence(sql, deadline);
            return;
        }
        sql.append(" and least(coalesce(c.carrier_deadline_at, 'infinity'::timestamptz), ")
                .append("coalesce(c.customer_deadline_at, 'infinity'::timestamptz)) <= ?\n");
        long days = "due_24h".equals(deadline) ? 1 : 7;
        Instant limit = "overdue".equals(deadline)
                ? Instant.now(clock)
                : Instant.now(clock).plus(days, ChronoUnit.DAYS);
        params.add(Timestamp.from(limit));
    }

    private static void appendDeadlinePresence(StringBuilder sql, String deadline) {
        if ("carrier".equals(deadline)) {
            sql.append(" and c.carrier_deadline_at is not null\n");
        } else if ("customer".equals(deadline)) {
            sql.append(" and c.customer_deadline_at is not null\n");
        } else {
            sql.append(" and c.carrier_deadline_at is null and c.customer_deadline_at is null\n");
        }
    }

    record SqlParts(String sql, List<Object> params) {
    }
}
