-- R69: a saving item may name the depot it goes to ("in Depot"); a savings plan buys into it
alter table planned_items add column depot_account_id bigint;
alter table planned_items
    add constraint fk_planned_items_depot_account foreign key (depot_account_id) references bank_accounts (id);
create index ix_planned_items_depot_account on planned_items (depot_account_id);
