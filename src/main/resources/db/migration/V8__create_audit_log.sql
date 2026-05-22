create table audit_log (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    actor_type text NOT NULL,
    actor_id text,
    entity_type text NOT NULL,
    entity_id uuid NOT NULL,
    action text NOT NULL,
    before_state jsonb,
    after_state jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT audit_log_actor_type_not_blank CHECK (length(btrim(actor_type)) > 0),
    CONSTRAINT audit_log_entity_type_not_blank CHECK (length(btrim(entity_type)) > 0),
    CONSTRAINT audit_log_action_not_blank CHECK (length(btrim(action)) > 0)
);

create index audit_log_tenant_entity_created_idx
    on audit_log (tenant_id, entity_type, entity_id, created_at DESC);
create index audit_log_tenant_created_idx on audit_log (tenant_id, created_at DESC);
