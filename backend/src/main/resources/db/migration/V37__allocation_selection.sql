-- AP 39e (section 28, R64): the selection of the allocation per user, as a JSON list of the unselected keys
-- (A:<asset>, K:<account>, R:<real asset>); null until the user changes it, then "Ohne Sachwerte" applies (F4).
-- Never change this file once merged.

alter table users add column allocation_excluded varchar(4000);
