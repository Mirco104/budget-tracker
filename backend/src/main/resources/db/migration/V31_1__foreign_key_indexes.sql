-- Indexes for foreign keys that had none: lookups by these columns and deletes of the referenced rows no longer scan
-- the whole table. Version 31.1, so the migrations V32 and V33 of the open pull requests stay in order.
create index ix_transactions_saving_goal on transactions (saving_goal_id);
create index ix_transactions_transfer_peer on transactions (transfer_peer_id);
create index ix_transactions_category_before_transfer on transactions (category_before_transfer_id);
create index ix_planned_items_category on planned_items (category_id);
create index ix_planned_items_account on planned_items (account_id);
create index ix_planned_items_reserve_account on planned_items (reserve_account_id);
create index ix_planned_items_saving_goal on planned_items (saving_goal_id);
create index ix_planned_items_import_batch on planned_items (import_batch_id);
create index ix_saving_goals_account on saving_goals (account_id);
create index ix_month_closings_saving_goal on month_closings (saving_goal_id);
create index ix_bank_account_sources_account on bank_account_sources (account_id);
