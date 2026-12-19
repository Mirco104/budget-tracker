-- Decision 128: the history of a coin from another source (Kraken), loaded once per key for all users.
alter table quotes add column origin varchar(20);

create table quote_histories (
    source_key varchar(40) primary key,
    status varchar(10) not null,
    pair varchar(20),
    checked_on date not null,
    constraint ck_quote_histories_status check (status in ('LOADED', 'NONE', 'FAILED'))
);
