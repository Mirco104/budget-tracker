-- AP 42a (section 31, R98, R99): saving goals are optional, the leftover of a month is not assigned any more and nothing
-- asks for a transfer because of a goal or reserve.
-- Never change this file once merged.

-- 31.3: every saving goal stays with its stand; nothing marks the ones section 30 made for a Sparrate.

-- A leftover assigned before still counts; a month closed without a goal has no meaning any more
delete from month_closings where saving_goal_id is null;
alter table month_closings alter column saving_goal_id set not null;

-- The hints on transfers (before R95)
drop table leftover_moves;
alter table transactions drop constraint fk_transactions_pot_refund;
drop index ix_transactions_pot_refund;
alter table transactions drop column pot_refund_id;
alter table transactions drop constraint fk_transactions_pot_account;
drop index ix_transactions_pot_account;
alter table transactions drop column pot_account_id;
alter table transactions drop column pot_settled;
