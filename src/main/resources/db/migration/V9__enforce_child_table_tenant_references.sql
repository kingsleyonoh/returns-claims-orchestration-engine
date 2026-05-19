alter table shipments
    add constraint shipments_id_tenant_unique unique (id, tenant_id);

alter table tenant_users
    add constraint tenant_users_id_tenant_unique unique (id, tenant_id);

alter table shipment_events
    add constraint shipment_events_tenant_shipment_fk
        foreign key (shipment_id, tenant_id) references shipments (id, tenant_id) on delete cascade;

alter table claim_cases
    add constraint claim_cases_tenant_shipment_fk
        foreign key (shipment_id, tenant_id) references shipments (id, tenant_id);

alter table claim_cases
    add constraint claim_cases_tenant_owner_fk
        foreign key (owner_user_id, tenant_id) references tenant_users (id, tenant_id);
