-- AP 42b (section 31, R109): on the day of a balance the order of entering decides. A balance remembers the last booking
-- entered before it; later bookings of the same day change the account. Everything entered before this update stays in the
-- balance of its day. The same for the total value of a depot (R75). A booking has the place of its id, or entry_order: that
-- of the entry a line of the bank replaced. Never change this file once merged.

alter table account_balances add column last_transaction_id bigint default 0 not null;
update account_balances set last_transaction_id = (select coalesce(max(id), 0) from transactions);

alter table depot_values add column last_transaction_id bigint default 0 not null;
update depot_values set last_transaction_id = (select coalesce(max(id), 0) from transactions);

alter table transactions add column entry_order bigint;
