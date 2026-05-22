create table shipments (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    external_shipment_id text,
    tracking_number text NOT NULL,
    carrier text NOT NULL,
    order_reference text,
    current_status text NOT NULL DEFAULT 'registered',
    recipient_snapshot jsonb NOT NULL DEFAULT '{}'::jsonb,
    delivery_address_snapshot jsonb NOT NULL DEFAULT '{}'::jsonb,
    metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
    last_event_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT shipments_tenant_carrier_tracking_key UNIQUE (tenant_id, carrier, tracking_number),
    CONSTRAINT shipments_carrier_check CHECK (carrier IN ('dhl', 'dpd', 'gls', 'manual')),
    CONSTRAINT shipments_tracking_number_not_blank CHECK (length(btrim(tracking_number)) > 0),
    CONSTRAINT shipments_current_status_check CHECK (
        current_status IN ('registered', 'in_transit', 'out_for_delivery', 'delivered',
                           'failed_attempt', 'returned', 'exception', 'unknown')
    )
);

create index shipments_tenant_status_idx on shipments (tenant_id, current_status);
create index shipments_tenant_updated_idx on shipments (tenant_id, updated_at DESC);
