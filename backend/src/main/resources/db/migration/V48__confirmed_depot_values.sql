-- AP 40c (section 29, R75, R76): an unchanged total of an earlier day whose value comes from the holdings. It confirms
-- the month, but it is no basis: later prices still count. Never change this file once merged.

alter table depot_values add column confirms_holdings boolean default false not null;
