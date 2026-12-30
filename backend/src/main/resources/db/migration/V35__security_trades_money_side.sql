-- AP 39c (section 28, R57 to R59, R70): a booking can belong to an asset ("gehört zu Anlage": income, or the money side
-- of a trade with its units), and a trade remembers whether it created its money side or took a saved booking.
-- Never change this file once merged.

alter table transactions add column asset_id bigint references assets (id) on delete set null;
alter table transactions add column units numeric(19, 8);
create index ix_transactions_asset on transactions (asset_id);

alter table security_trades add column money_created boolean not null default false;
