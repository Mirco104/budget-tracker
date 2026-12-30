-- AP 42a (section 31, R98, R99): saving goals are optional, the leftover of a month is not assigned any more and nothing
-- asks for a transfer because of a goal or reserve.
-- Never change this file once merged.

-- 31.3: a goal the app made for a Sparrate is hidden like a deleted one, so its money is free and past months stay; the
-- Sparrate goes on without a goal. Such goals exist only where section 30 already ran: called like the Sparrate, without
-- target and date, with a take-over that is worked out (PotConversion) and no stand the user entered. Any other stays.
update saving_goals set archived = true
where archived = false
  and (target_amount is null or target_amount = 0)
  and target_date is null
  and exists (select 1 from planned_items i
              where i.saving_goal_id = saving_goals.id and i.saving = true
                and lower(trim(i.name)) = lower(trim(saving_goals.name)))
  and exists (select 1 from pot_adjustments a
              where a.saving_goal_id = saving_goals.id and a.kind = 'TAKEN_OVER'
                and a.amount is not null and a.pending_stand is null)
  and not exists (select 1 from pot_adjustments a
                  where a.saving_goal_id = saving_goals.id and a.kind in ('OPENING', 'MANUAL'));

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
