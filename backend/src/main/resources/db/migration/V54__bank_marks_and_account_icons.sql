-- R112, R113 (decision 249): short name and color of a bank, icon of an account. Never change this file once merged.

-- Empty: taken from the name
alter table banks add column short_name varchar(3);
-- The banks of a user get different colors in the order they were created
alter table banks add column color integer default 0 not null;
update banks set color = mod((select count(*) from banks b where b.owner_id = banks.owner_id and b.id < banks.id), 6);
alter table banks add constraint ck_banks_color check (color between 0 and 5);

-- Empty: by the kind of the account
alter table bank_accounts add column icon varchar(5);
alter table bank_accounts add constraint ck_bank_accounts_icon
    check (icon in ('CARD', 'SAFE', 'HOME', 'CASH', 'BANK', 'CHART'));
