alter table claim_cases
    add constraint claim_cases_id_tenant_unique unique (id, tenant_id);

create table evidence_items (
    id uuid primary key default gen_random_uuid(),
    tenant_id uuid not null references tenants(id) on delete cascade,
    case_id uuid not null,
    evidence_type text not null,
    title text not null,
    storage_ref text,
    content_hash text,
    captured_at timestamptz,
    payload jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint evidence_items_tenant_case_fk
        foreign key (case_id, tenant_id) references claim_cases (id, tenant_id) on delete cascade,
    constraint evidence_items_evidence_type_not_blank check (length(btrim(evidence_type)) > 0),
    constraint evidence_items_title_not_blank check (length(btrim(title)) > 0)
);

create index evidence_items_tenant_case_idx on evidence_items (tenant_id, case_id);
create index evidence_items_tenant_type_idx on evidence_items (tenant_id, evidence_type);
create index evidence_items_tenant_content_hash_idx on evidence_items (tenant_id, content_hash)
    where content_hash is not null;

create table resolution_actions (
    id uuid primary key default gen_random_uuid(),
    tenant_id uuid not null references tenants(id) on delete cascade,
    case_id uuid not null,
    action_type text not null,
    status text not null default 'queued',
    idempotency_key text not null,
    payload jsonb not null default '{}'::jsonb,
    result jsonb not null default '{}'::jsonb,
    run_after timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint resolution_actions_tenant_case_fk
        foreign key (case_id, tenant_id) references claim_cases (id, tenant_id) on delete cascade,
    constraint resolution_actions_tenant_idempotency_key unique (tenant_id, idempotency_key),
    constraint resolution_actions_action_type_check check (
        action_type in ('refund', 'reship', 'reissue_label', 'file_carrier_claim', 'escalate_dispute', 'close_no_action')
    ),
    constraint resolution_actions_status_check check (
        status in ('queued', 'running', 'succeeded', 'failed', 'canceled')
    ),
    constraint resolution_actions_idempotency_key_not_blank check (length(btrim(idempotency_key)) > 0)
);

create index resolution_actions_tenant_case_idx on resolution_actions (tenant_id, case_id);
create index resolution_actions_tenant_status_run_after_idx on resolution_actions (tenant_id, status, run_after);

create table carrier_exports (
    id uuid primary key default gen_random_uuid(),
    tenant_id uuid not null references tenants(id) on delete cascade,
    case_id uuid not null,
    carrier text not null,
    format text not null,
    status text not null default 'queued',
    file_path text,
    payload_snapshot jsonb not null default '{}'::jsonb,
    submitted_at timestamptz,
    failure_reason text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint carrier_exports_tenant_case_fk
        foreign key (case_id, tenant_id) references claim_cases (id, tenant_id) on delete cascade,
    constraint carrier_exports_carrier_check check (carrier in ('dhl', 'dpd', 'gls', 'manual')),
    constraint carrier_exports_format_check check (format in ('csv', 'json')),
    constraint carrier_exports_status_check check (status in ('queued', 'generated', 'submitted', 'failed', 'canceled'))
);

create index carrier_exports_tenant_case_idx on carrier_exports (tenant_id, case_id);
create index carrier_exports_tenant_status_idx on carrier_exports (tenant_id, status);
create index carrier_exports_tenant_submitted_idx on carrier_exports (tenant_id, submitted_at)
    where submitted_at is not null;
