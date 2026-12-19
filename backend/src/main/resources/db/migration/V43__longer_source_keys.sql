-- Coin ids of CoinGecko can be longer than 40 characters (e.g. COINGECKO:ishares-bitcoin-trust-ondo-tokenized).
alter table assets alter column source_key set data type varchar(120);
alter table quotes alter column source_key set data type varchar(120);
alter table quote_histories alter column source_key set data type varchar(120);
