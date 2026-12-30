-- Issue #341: the asset classes private equity and other. Never change this file once merged.
alter table assets drop constraint ck_assets_class;
alter table assets add constraint ck_assets_class
    check (asset_class in ('ETF', 'STOCK', 'FUND', 'BOND', 'CRYPTO', 'COMMODITY', 'PRIVATE_EQUITY', 'OTHER'));
