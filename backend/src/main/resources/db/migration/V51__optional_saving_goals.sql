-- AP 42a (section 31, R98, R99): saving goals are optional, the leftover of a month is not assigned any more and nothing
-- asks for a transfer because of a goal or reserve.
-- Never change this file once merged.

-- 31.3: a goal without target and date that is called like its Sparrate was made by the app. It is hidden like a deleted
-- one, so its money is free and past months stay; the Sparrate goes on without a goal.
update saving_goals set archived = true
where archived = false
  and (target_amount is null or target_amount = 0)
  and target_date is null
  and exists (select 1 from planned_items i
              where i.saving_goal_id = saving_goals.id and i.saving = true
                and lower(trim(i.name)) = lower(trim(saving_goals.name)));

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
