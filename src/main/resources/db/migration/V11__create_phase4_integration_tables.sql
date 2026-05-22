create table integration_settings (
    id uuid primary key default gen_random_uuid(),
    tenant_id uuid not null references tenants(id) on delete cascade,
    integration_name text not null,
    enabled boolean not null default false,
    config jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint integration_settings_tenant_name_unique unique (tenant_id, integration_name),
    constraint integration_settings_name_not_blank check (length(btrim(integration_name)) > 0)
);

create index integration_settings_tenant_enabled_idx on integration_settings (tenant_id, enabled);

create table ingestion_cursors (
    id uuid primary key default gen_random_uuid(),
    tenant_id uuid not null references tenants(id) on delete cascade,
    source_name text not null,
    consumer_group text not null,
    last_message_id text,
    last_seen_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint ingestion_cursors_tenant_source_group_unique unique (tenant_id, source_name, consumer_group),
    constraint ingestion_cursors_source_name_not_blank check (length(btrim(source_name)) > 0),
    constraint ingestion_cursors_consumer_group_not_blank check (length(btrim(consumer_group)) > 0)
);

create index ingestion_cursors_tenant_source_idx on ingestion_cursors (tenant_id, source_name);
create index ingestion_cursors_tenant_last_seen_idx on ingestion_cursors (tenant_id, last_seen_at)
    where last_seen_at is not null;

create table notification_outbox (
    id uuid primary key default gen_random_uuid(),
    tenant_id uuid not null references tenants(id) on delete cascade,
    event_type text not null,
    event_id text not null,
    payload jsonb not null,
    status text not null default 'pending',
    attempts integer not null default 0,
    next_attempt_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint notification_outbox_tenant_event_unique unique (tenant_id, event_id),
    constraint notification_outbox_event_type_not_blank check (length(btrim(event_type)) > 0),
    constraint notification_outbox_event_id_not_blank check (length(btrim(event_id)) > 0),
    constraint notification_outbox_attempts_non_negative check (attempts >= 0),
    constraint notification_outbox_status_check check (status in ('pending', 'dispatching', 'sent', 'failed', 'canceled'))
);

create index notification_outbox_tenant_status_next_attempt_idx
    on notification_outbox (tenant_id, status, next_attempt_at);
create index notification_outbox_tenant_event_type_idx on notification_outbox (tenant_id, event_type);

create table workflow_triggers (
    id uuid primary key default gen_random_uuid(),
    tenant_id uuid not null references tenants(id) on delete cascade,
    case_id uuid not null,
    trigger_type text not null,
    status text not null default 'pending',
    payload jsonb not null default '{}'::jsonb,
    external_execution_id text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint workflow_triggers_tenant_case_fk
        foreign key (case_id, tenant_id) references claim_cases (id, tenant_id) on delete cascade,
    constraint workflow_triggers_trigger_type_not_blank check (length(btrim(trigger_type)) > 0),
    constraint workflow_triggers_status_check check (status in ('pending', 'dispatching', 'triggered', 'failed', 'canceled'))
);

create index workflow_triggers_tenant_case_idx on workflow_triggers (tenant_id, case_id);
create index workflow_triggers_tenant_status_idx on workflow_triggers (tenant_id, status);
create index workflow_triggers_tenant_external_execution_idx
    on workflow_triggers (tenant_id, external_execution_id)
    where external_execution_id is not null;
