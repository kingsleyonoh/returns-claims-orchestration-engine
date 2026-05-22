package com.klevar.claims.ui;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class DashboardQueryService {

    private static final List<String> STATUSES = List.of("intake", "waiting_evidence", "in_review", "submitted",
            "approved", "rejected", "resolved", "closed");

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public DashboardQueryService(JdbcTemplate jdbcTemplate, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    public DashboardMetrics metrics(TenantContext tenantContext) {
        requireTenant(tenantContext);
        UUID tenantId = tenantContext.tenantId();
        List<StatusCount> statusCounts = statusCounts(tenantId);
        DeadlineRisk deadlineRisk = deadlineRisk(tenantId);
        List<CarrierWorkload> carrierWorkload = carrierWorkload(tenantId);
        ResolutionTime resolutionTime = resolutionTime(tenantId);
        int openCases = statusCounts.stream()
                .filter(count -> !List.of("resolved", "closed").contains(count.status()))
                .mapToInt(StatusCount::count)
                .sum();
        int resolvedCases = statusCounts.stream()
                .filter(count -> List.of("resolved", "closed").contains(count.status()))
                .mapToInt(StatusCount::count)
                .sum();
        int totalCases = openCases + resolvedCases;
        return new DashboardMetrics(totalCases, openCases, resolvedCases, statusCounts, deadlineRisk,
                carrierWorkload, resolutionTime);
    }

    private List<StatusCount> statusCounts(UUID tenantId) {
        Map<String, Integer> counts = jdbcTemplate.query("""
                select status, count(*)::int as case_count
                from claim_cases
                where tenant_id = ?
                group by status
                """, rs -> {
            java.util.LinkedHashMap<String, Integer> rows = new java.util.LinkedHashMap<>();
            while (rs.next()) {
                rows.put(rs.getString("status"), rs.getInt("case_count"));
            }
            return rows;
        }, tenantId);
        return STATUSES.stream().map(status -> new StatusCount(status, counts.getOrDefault(status, 0))).toList();
    }

    private DeadlineRisk deadlineRisk(UUID tenantId) {
        Instant now = Instant.now(clock);
        Instant due24 = now.plus(Duration.ofHours(24));
        Instant due7 = now.plus(Duration.ofDays(7));
        return jdbcTemplate.queryForObject("""
                with open_cases as (
                    select least(
                        coalesce(carrier_deadline_at, 'infinity'::timestamptz),
                        coalesce(customer_deadline_at, 'infinity'::timestamptz)
                    ) as nearest_deadline
                    from claim_cases
                    where tenant_id = ? and status not in ('resolved', 'closed')
                )
                select count(*) filter (where nearest_deadline < ?)::int as overdue_count,
                       count(*) filter (where nearest_deadline >= ? and nearest_deadline < ?)::int as due_24h_count,
                       count(*) filter (where nearest_deadline >= ? and nearest_deadline < ?)::int as due_7d_count,
                       count(*) filter (where nearest_deadline = 'infinity'::timestamptz)::int as no_deadline_count
                from open_cases
                """, (rs, rowNum) -> new DeadlineRisk(rs.getInt("overdue_count"),
                        rs.getInt("due_24h_count"), rs.getInt("due_7d_count"), rs.getInt("no_deadline_count")),
                tenantId, Timestamp.from(now), Timestamp.from(now), Timestamp.from(due24), Timestamp.from(due24),
                Timestamp.from(due7));
    }

    private List<CarrierWorkload> carrierWorkload(UUID tenantId) {
        return jdbcTemplate.query("""
                select coalesce(s.carrier, 'manual') as carrier, count(*)::int as open_count
                from claim_cases c
                left join shipments s on s.tenant_id = c.tenant_id and s.id = c.shipment_id
                where c.tenant_id = ? and c.status not in ('resolved', 'closed')
                group by coalesce(s.carrier, 'manual')
                order by open_count desc, carrier asc
                """, (rs, rowNum) -> new CarrierWorkload(rs.getString("carrier"), rs.getInt("open_count")), tenantId);
    }

    private ResolutionTime resolutionTime(UUID tenantId) {
        return jdbcTemplate.queryForObject("""
                select count(*)::int as resolved_count,
                       coalesce(avg(extract(epoch from (updated_at - created_at)) / 3600.0), 0.0) as average_hours
                from claim_cases
                where tenant_id = ? and status in ('resolved', 'closed')
                """, (rs, rowNum) -> mapResolution(rs), tenantId);
    }

    private static ResolutionTime mapResolution(ResultSet rs) throws SQLException {
        return new ResolutionTime(rs.getInt("resolved_count"), rs.getDouble("average_hours"));
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record DashboardMetrics(int totalCases, int openCases, int resolvedCases,
            List<StatusCount> statusCounts, DeadlineRisk deadlineRisk, List<CarrierWorkload> carrierWorkload,
            ResolutionTime resolutionTime) {
    }

    public record StatusCount(String status, int count) {
    }

    public record DeadlineRisk(int overdueCount, int due24hCount, int due7dCount, int noDeadlineCount) {
    }

    public record CarrierWorkload(String carrier, int openCount) {
    }

    public record ResolutionTime(int resolvedCount, double averageHours) {
        public String formattedAverageHours() {
            return "%.1fh".formatted(averageHours);
        }
    }
}
