CREATE TABLE tenant_users (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    email text NOT NULL,
    display_name text NOT NULL,
    role text NOT NULL,
    password_hash text,
    is_active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT tenant_users_tenant_id_email_key UNIQUE (tenant_id, email),
    CONSTRAINT tenant_users_email_not_blank CHECK (length(btrim(email)) > 0),
    CONSTRAINT tenant_users_display_name_not_blank CHECK (length(btrim(display_name)) > 0),
    CONSTRAINT tenant_users_role_check CHECK (role IN ('admin', 'manager', 'agent', 'viewer'))
);

CREATE INDEX tenant_users_tenant_active_idx ON tenant_users (tenant_id, is_active);
