-- Keeps only the accounts in :accounts (comma-separated e-mails) with their data (#227, decision 114).
-- Runs only in the throwaway database of scripts/test-copy.sh, never in production or in the test environment.
-- Prints the e-mails of the kept accounts, one per line.
\set ON_ERROR_STOP on

begin;

create temp table keep_users on commit drop as
select u.id
from users u
where u.email in (select lower(trim(e)) from unnest(string_to_array(:'accounts', ',')) e where trim(e) <> '');

-- Foreign keys are checked at the end instead, so the order of the deletes does not matter
set local session_replication_role = replica;

do $$
declare
    t record;
begin
    -- Every table is handled below or has owner_id; any other table could carry data of other accounts
    for t in
        select table_name from information_schema.tables where table_schema = 'public' and table_type = 'BASE TABLE'
    loop
        if t.table_name in ('users', 'flyway_schema_history', 'category_target', 'recurring_exceptions',
                            'passkeys', 'device_tokens', 'password_resets', 'invitations') then
            continue;
        end if;
        if not exists (select 1 from information_schema.columns
                       where table_schema = 'public' and table_name = t.table_name and column_name = 'owner_id') then
            raise exception 'Tabelle % ist im Filter nicht berücksichtigt (scripts/test-env/filter-accounts.sql).',
                t.table_name;
        end if;
        execute format('delete from %I where owner_id not in (select id from keep_users)', t.table_name);
    end loop;
end
$$;

-- Tables without owner_id, through their parent
delete from category_target where category_id not in (select id from category);
delete from recurring_exceptions where recurring_id not in (select id from recurring_transactions);

-- Of every account: passkeys belong to the production domain, device tokens and open links do not apply here
delete from passkeys;
delete from device_tokens;
delete from password_resets;
delete from invitations;

delete from users where id not in (select id from keep_users);

set local session_replication_role = origin;

-- No row may point to a deleted one (single-column foreign keys, the only kind in the schema)
do $$
declare
    fk record;
    orphans bigint;
begin
    if exists (select 1 from pg_constraint where contype = 'f' and connamespace = 'public'::regnamespace
               and array_length(conkey, 1) > 1) then
        raise exception 'Ein Fremdschlüssel über mehrere Spalten wird nicht geprüft (scripts/test-env/filter-accounts.sql).';
    end if;
    for fk in
        select c.conrelid::regclass as tbl, a.attname as col, c.confrelid::regclass as ref, r.attname as refcol
        from pg_constraint c
        join pg_attribute a on a.attrelid = c.conrelid and a.attnum = c.conkey[1]
        join pg_attribute r on r.attrelid = c.confrelid and r.attnum = c.confkey[1]
        where c.contype = 'f' and c.connamespace = 'public'::regnamespace
    loop
        execute format('select count(*) from %s x where x.%I is not null and not exists '
                       '(select 1 from %s y where y.%I = x.%I)', fk.tbl, fk.col, fk.ref, fk.refcol, fk.col)
            into orphans;
        if orphans > 0 then
            raise exception '% Zeilen in % verweisen über % auf gelöschte Daten in %.', orphans, fk.tbl, fk.col, fk.ref;
        end if;
    end loop;
end
$$;

commit;

\pset tuples_only on
\pset format unaligned
select email from users order by email;
