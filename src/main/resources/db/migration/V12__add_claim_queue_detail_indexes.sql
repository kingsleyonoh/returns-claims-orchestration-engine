create index claim_cases_tenant_queue_filter_idx
    on claim_cases (tenant_id, status, priority, case_type, owner_user_id, updated_at desc);

create index claim_cases_tenant_queue_deadline_idx
    on claim_cases (tenant_id, carrier_deadline_at, customer_deadline_at, updated_at desc)
    where carrier_deadline_at is not null or customer_deadline_at is not null;

create index shipments_tenant_id_carrier_idx
    on shipments (tenant_id, id, carrier) include (tracking_number);

create index evidence_items_tenant_case_created_idx
    on evidence_items (tenant_id, case_id, created_at asc);

create index resolution_actions_tenant_case_created_idx
    on resolution_actions (tenant_id, case_id, created_at asc);

create index carrier_exports_tenant_case_created_idx
    on carrier_exports (tenant_id, case_id, created_at asc);
