create table claim_cases (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id uuid NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    shipment_id uuid REFERENCES shipments(id) ON DELETE SET NULL,
    claim_number text NOT NULL,
    case_type text NOT NULL,
    status text NOT NULL DEFAULT 'intake',
    priority text NOT NULL DEFAULT 'medium',
    owner_user_id uuid REFERENCES tenant_users(id) ON DELETE SET NULL,
    carrier_deadline_at timestamptz,
    customer_deadline_at timestamptz,
    estimated_amount numeric(12,2),
    refund_amount numeric(12,2),
    reimbursement_amount numeric(12,2),
    currency char(3) NOT NULL,
    summary text NOT NULL,
    classification jsonb NOT NULL DEFAULT '{}'::jsonb,
    resolution_summary text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT claim_cases_tenant_claim_number_key UNIQUE (tenant_id, claim_number),
    CONSTRAINT claim_cases_claim_number_not_blank CHECK (length(btrim(claim_number)) > 0),
    CONSTRAINT claim_cases_case_type_check CHECK (
        case_type IN ('failed_attempt', 'return_request', 'delivery_exception',
                      'incorrect_address', 'customer_refund', 'carrier_reimbursement',
                      'lost_parcel', 'damage_claim')
    ),
    CONSTRAINT claim_cases_status_check CHECK (
        status IN ('intake', 'waiting_evidence', 'in_review', 'submitted',
                   'approved', 'rejected', 'resolved', 'closed')
    ),
    CONSTRAINT claim_cases_priority_check CHECK (priority IN ('low', 'medium', 'high', 'urgent')),
    CONSTRAINT claim_cases_currency_iso CHECK (currency ~ '^[A-Z]{3}$')
);

create index claim_cases_tenant_status_idx on claim_cases (tenant_id, status);
create index claim_cases_tenant_owner_idx on claim_cases (tenant_id, owner_user_id);
create index claim_cases_tenant_updated_idx on claim_cases (tenant_id, updated_at DESC);
