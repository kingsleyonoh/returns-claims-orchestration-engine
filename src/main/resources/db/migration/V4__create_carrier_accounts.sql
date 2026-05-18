CREATE TABLE carrier_accounts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    carrier text NOT NULL,
    display_name text NOT NULL,
    claims_portal_url text,
    claim_deadline_days integer NOT NULL DEFAULT 14,
    evidence_requirements jsonb NOT NULL DEFAULT '{}'::jsonb,
    export_format text NOT NULL DEFAULT 'csv',
    enabled boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT carrier_accounts_tenant_id_carrier_display_name_key UNIQUE (tenant_id, carrier, display_name),
    CONSTRAINT carrier_accounts_carrier_check CHECK (carrier IN ('dhl', 'dpd', 'gls', 'manual')),
    CONSTRAINT carrier_accounts_display_name_not_blank CHECK (length(btrim(display_name)) > 0),
    CONSTRAINT carrier_accounts_claim_deadline_positive CHECK (claim_deadline_days > 0),
    CONSTRAINT carrier_accounts_export_format_check CHECK (export_format IN ('csv', 'json'))
);

CREATE INDEX carrier_accounts_tenant_enabled_idx ON carrier_accounts (tenant_id, enabled);
