create table shipment_events (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    shipment_id uuid NOT NULL REFERENCES shipments(id) ON DELETE CASCADE,
    source_event_id text,
    carrier text NOT NULL,
    status text NOT NULL,
    occurred_at timestamptz NOT NULL,
    payload jsonb NOT NULL DEFAULT '{}'::jsonb,
    dedup_key text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT shipment_events_tenant_dedup_key UNIQUE (tenant_id, dedup_key),
    CONSTRAINT shipment_events_carrier_check CHECK (carrier IN ('dhl', 'dpd', 'gls', 'manual')),
    CONSTRAINT shipment_events_status_check CHECK (
        status IN ('registered', 'in_transit', 'out_for_delivery', 'delivered',
                   'failed_attempt', 'returned', 'exception', 'unknown')
    ),
    CONSTRAINT shipment_events_dedup_key_not_blank CHECK (length(btrim(dedup_key)) > 0)
);

create index shipment_events_tenant_shipment_occurred_idx
    on shipment_events (tenant_id, shipment_id, occurred_at DESC);
create index shipment_events_tenant_status_occurred_idx
    on shipment_events (tenant_id, status, occurred_at DESC);
