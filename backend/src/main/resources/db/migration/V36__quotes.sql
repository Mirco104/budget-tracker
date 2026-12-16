-- AP 39d (section 28.5, R61): the shared cache of closing prices from a free quote source. It holds no user data:
-- only the key of the source (e.g. COINGECKO:bitcoin), the day and the price in euro. Never change this file once merged.

create table quotes (
    source_key varchar(40) not null,
    quote_date date not null,
    price numeric(19, 6) not null,
    primary key (source_key, quote_date),
    constraint ck_quotes_positive check (price > 0)
);
