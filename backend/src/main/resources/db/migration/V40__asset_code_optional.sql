-- Decision 126: an asset with prices by hand needs neither ISIN nor symbol
alter table assets drop constraint ck_assets_code;
