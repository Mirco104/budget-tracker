-- Ticket #238 (decision 124): an imported transfer points to its counterpart for display only (unlike the pair of
-- 27f3, each side stays on its own); the IBAN of the other side is kept for a transfer without a counterpart in the
-- app. Deleting one side clears the pointer. Never change this file once merged.

alter table transactions add column counterparty_iban varchar(34);
alter table transactions add column transfer_counterpart_id bigint;
alter table transactions
    add constraint fk_transactions_transfer_counterpart foreign key (transfer_counterpart_id)
        references transactions (id) on delete set null;
