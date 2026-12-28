-- AP 40b (section 29, R79, R80): a run belongs to one term of a savings plan, and its purchases are linked to it.
-- Runs saved before have no term_date and still count for all terms of their month (run_month). A split can end
-- ("Nur zur Seite legen"): valid_to is its last day, null while it goes on. The price of a purchase gets 12 decimals, so
-- that units x price is the paid amount for tiny coin prices too. Never change this file once merged.

alter table savings_plan_runs add column term_date date;
alter table savings_plan_runs drop constraint uq_savings_plan_runs;
alter table savings_plan_runs add constraint uq_savings_plan_runs unique (owner_id, item_key, term_date);
create index ix_savings_plan_runs_month on savings_plan_runs (owner_id, item_key, run_month);

alter table security_trades add column savings_plan_run_id bigint;
alter table security_trades add constraint fk_security_trades_run
    foreign key (savings_plan_run_id) references savings_plan_runs (id) on delete set null;
create index ix_security_trades_run on security_trades (savings_plan_run_id);

alter table savings_plan_splits add column valid_to date;

alter table security_trades alter column price set data type numeric(25, 12);
