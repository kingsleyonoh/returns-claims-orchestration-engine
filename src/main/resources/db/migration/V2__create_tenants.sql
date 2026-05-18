CREATE TABLE tenants (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    slug text NOT NULL,
    display_name text NOT NULL,
    legal_name text,
    api_key_hash text NOT NULL,
    timezone text NOT NULL DEFAULT 'UTC',
    default_currency char(3) NOT NULL DEFAULT 'USD',
    self_registration_source text,
    is_active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT tenants_slug_key UNIQUE (slug),
    CONSTRAINT tenants_slug_not_blank CHECK (length(btrim(slug)) > 0),
    CONSTRAINT tenants_display_name_not_blank CHECK (length(btrim(display_name)) > 0),
    CONSTRAINT tenants_api_key_hash_not_blank CHECK (length(btrim(api_key_hash)) > 0),
    CONSTRAINT tenants_default_currency_iso CHECK (default_currency ~ '^[A-Z]{3}$')
);

CREATE INDEX tenants_active_slug_idx ON tenants (is_active, slug);
