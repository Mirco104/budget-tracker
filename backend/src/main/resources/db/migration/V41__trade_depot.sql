-- Decision 127: an asset belongs to no depot; every trade names its depot, a position is asset x depot.
alter table security_trades add column depot_account_id bigint;
update security_trades set depot_account_id = (select a.depot_account_id from assets a where a.id = security_trades.asset_id);
alter table security_trades alter column depot_account_id set not null;
alter table security_trades add constraint fk_security_trades_depot foreign key (depot_account_id) references bank_accounts (id);
create index ix_security_trades_depot on security_trades (depot_account_id);

drop index ix_assets_depot;
alter table assets drop column depot_account_id;
