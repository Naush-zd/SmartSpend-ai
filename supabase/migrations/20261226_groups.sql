-- SmartSpend AI — shared groups (Splitwise-style).
--
-- Run this in the Supabase SQL editor AFTER schema.sql. It only adds objects;
-- the older single-user `splits` / `split_members` tables are left untouched.
--
-- Model
--   groups          a shared ledger (trip, flat, ...)
--   group_members   real accounts in the group
--   group_expenses  one bill, and how it was split
--   expense_shares  per person: how much they PAID and how much they OWE.
--                   Both columns sum to the expense amount.
--   settlements     "A paid B ₹x" to settle up
--
-- A member's net balance = sum(paid) - sum(owed) + sum(sent) - sum(received).
-- Positive means the group owes them.
--
-- Security
--   Members can READ everything in their groups (RLS select policies).
--   There are no insert/update/delete policies: every write goes through the
--   security-definer functions below, which check membership and that shares
--   balance. That keeps clients from writing a lopsided ledger directly.

create schema if not exists private;

-- ------------------------------------------------------------------
-- Tables
-- ------------------------------------------------------------------

create table public.groups (
  id uuid primary key default gen_random_uuid(),
  name text not null check (length(btrim(name)) between 1 and 80),
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now()
);
create index groups_created_by_idx on public.groups (created_by);

create table public.group_members (
  group_id uuid not null references public.groups(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  joined_at timestamptz not null default now(),
  primary key (group_id, user_id)
);
-- the PK covers lookups by group_id; this one covers "my groups"
create index group_members_user_id_idx on public.group_members (user_id);

create table public.group_expenses (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups(id) on delete cascade,
  title text not null check (length(btrim(title)) between 1 and 120),
  amount numeric(12,2) not null check (amount > 0),
  category text not null default 'Other',
  split_type text not null check (split_type in ('equal', 'exact', 'percent', 'shares')),
  receipt_id uuid references public.receipts(id) on delete set null,
  expense_date date not null default current_date,
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now()
);
create index group_expenses_group_id_idx on public.group_expenses (group_id, expense_date desc);
create index group_expenses_receipt_id_idx on public.group_expenses (receipt_id);
create index group_expenses_created_by_idx on public.group_expenses (created_by);

create table public.expense_shares (
  expense_id uuid not null references public.group_expenses(id) on delete cascade,
  user_id uuid not null references auth.users(id),
  paid numeric(12,2) not null default 0 check (paid >= 0),
  owed numeric(12,2) not null default 0 check (owed >= 0),
  primary key (expense_id, user_id),
  check (paid > 0 or owed > 0)
);
create index expense_shares_user_id_idx on public.expense_shares (user_id);

create table public.settlements (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups(id) on delete cascade,
  from_user uuid not null references auth.users(id),
  to_user uuid not null references auth.users(id),
  amount numeric(12,2) not null check (amount > 0),
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now(),
  check (from_user <> to_user)
);
create index settlements_group_id_idx on public.settlements (group_id, created_at desc);
create index settlements_from_user_idx on public.settlements (from_user);
create index settlements_to_user_idx on public.settlements (to_user);
create index settlements_created_by_idx on public.settlements (created_by);

create index if not exists profiles_email_lower_idx on public.profiles (lower(email));

-- ------------------------------------------------------------------
-- Membership helpers (private schema: not exposed through the API).
-- SECURITY DEFINER so policies can check membership without recursing
-- into group_members' own RLS.
-- ------------------------------------------------------------------

create or replace function private.is_group_member(p_group_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.group_members
    where group_id = p_group_id and user_id = (select auth.uid())
  );
$$;

create or replace function private.shares_group_with(p_user_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
    from public.group_members mine
    join public.group_members theirs on theirs.group_id = mine.group_id
    where mine.user_id = (select auth.uid()) and theirs.user_id = p_user_id
  );
$$;

-- Policies run as the calling role, so `authenticated` must be able to
-- execute these. They only ever answer questions about the caller.
revoke all on schema private from public;
grant usage on schema private to authenticated;
revoke execute on function private.is_group_member(uuid) from public;
revoke execute on function private.shares_group_with(uuid) from public;
grant execute on function private.is_group_member(uuid) to authenticated;
grant execute on function private.shares_group_with(uuid) to authenticated;

-- ------------------------------------------------------------------
-- Row Level Security (read-only for clients)
-- ------------------------------------------------------------------

alter table public.groups enable row level security;
alter table public.group_members enable row level security;
alter table public.group_expenses enable row level security;
alter table public.expense_shares enable row level security;
alter table public.settlements enable row level security;

create policy "members can view their groups" on public.groups
  for select to authenticated
  using ((select private.is_group_member(id)));

create policy "members can view group members" on public.group_members
  for select to authenticated
  using ((select private.is_group_member(group_id)));

create policy "members can view group expenses" on public.group_expenses
  for select to authenticated
  using ((select private.is_group_member(group_id)));

create policy "members can view expense shares" on public.expense_shares
  for select to authenticated
  using (exists (
    select 1 from public.group_expenses e
    where e.id = expense_shares.expense_id
      and (select private.is_group_member(e.group_id))));

create policy "members can view settlements" on public.settlements
  for select to authenticated
  using ((select private.is_group_member(group_id)));

-- so members can see each other's name / email
create policy "users can view profiles of group co-members" on public.profiles
  for select to authenticated
  using ((select private.shares_group_with(id)));

-- ------------------------------------------------------------------
-- Write functions (exposed as RPC). Each one checks the caller itself.
-- ------------------------------------------------------------------

-- Look up a SmartSpend account by email; raises if there isn't one.
create or replace function private.user_id_for_email(p_email text)
returns uuid
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_id uuid;
begin
  select id into v_id from public.profiles where lower(email) = lower(btrim(p_email));
  if v_id is null then
    raise exception 'No SmartSpend account for %', btrim(p_email)
      using errcode = 'P0002';
  end if;
  return v_id;
end;
$$;
revoke execute on function private.user_id_for_email(text) from public;

-- Create a group with the caller plus any members given by email.
-- All-or-nothing: an unknown email rolls the whole thing back.
create or replace function public.create_group(p_name text, p_member_emails text[] default '{}')
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := (select auth.uid());
  v_group uuid;
  v_email text;
begin
  if v_uid is null then
    raise exception 'Not signed in' using errcode = '28000';
  end if;
  insert into public.groups (name, created_by) values (btrim(p_name), v_uid)
    returning id into v_group;
  insert into public.group_members (group_id, user_id) values (v_group, v_uid);
  foreach v_email in array coalesce(p_member_emails, '{}') loop
    if btrim(v_email) <> '' then
      insert into public.group_members (group_id, user_id)
      values (v_group, private.user_id_for_email(v_email))
      on conflict do nothing;
    end if;
  end loop;
  return v_group;
end;
$$;

create or replace function public.add_group_member(p_group_id uuid, p_email text)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid;
begin
  if not private.is_group_member(p_group_id) then
    raise exception 'Group not found' using errcode = '42501';
  end if;
  v_user := private.user_id_for_email(p_email);
  insert into public.group_members (group_id, user_id) values (p_group_id, v_user)
    on conflict do nothing;
  return v_user;
end;
$$;

-- p_shares: [{"user_id": "...", "paid": 120.00, "owed": 40.00}, ...]
-- Shares are calculated by the backend; this function enforces that they
-- are for group members and that paid and owed each sum to p_amount.
create or replace function public.create_group_expense(
  p_group_id uuid,
  p_title text,
  p_amount numeric,
  p_category text,
  p_split_type text,
  p_shares jsonb,
  p_expense_date date default null,
  p_receipt_id uuid default null
)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := (select auth.uid());
  v_expense uuid;
  v_paid numeric;
  v_owed numeric;
  v_outsiders int;
begin
  if not private.is_group_member(p_group_id) then
    raise exception 'Group not found' using errcode = '42501';
  end if;
  if jsonb_typeof(p_shares) <> 'array' or jsonb_array_length(p_shares) = 0 then
    raise exception 'Shares are required' using errcode = '22023';
  end if;

  select coalesce(sum((s->>'paid')::numeric), 0), coalesce(sum((s->>'owed')::numeric), 0)
    into v_paid, v_owed
  from jsonb_array_elements(p_shares) s;
  if v_paid <> p_amount or v_owed <> p_amount then
    raise exception 'Shares must add up to the amount (paid %, owed %, amount %)',
      v_paid, v_owed, p_amount using errcode = '22023';
  end if;

  select count(*) into v_outsiders
  from jsonb_array_elements(p_shares) s
  where not exists (
    select 1 from public.group_members m
    where m.group_id = p_group_id and m.user_id = (s->>'user_id')::uuid);
  if v_outsiders > 0 then
    raise exception 'Everyone in the split must be a member of the group' using errcode = '22023';
  end if;

  if p_receipt_id is not null and not exists (
    select 1 from public.receipts where id = p_receipt_id and user_id = v_uid) then
    raise exception 'Receipt not found' using errcode = '42501';
  end if;

  insert into public.group_expenses
    (group_id, title, amount, category, split_type, receipt_id, expense_date, created_by)
  values
    (p_group_id, btrim(p_title), p_amount, coalesce(nullif(btrim(p_category), ''), 'Other'),
     p_split_type, p_receipt_id, coalesce(p_expense_date, current_date), v_uid)
  returning id into v_expense;

  -- duplicate user_ids hit the primary key and roll everything back
  insert into public.expense_shares (expense_id, user_id, paid, owed)
  select v_expense, (s->>'user_id')::uuid,
         coalesce((s->>'paid')::numeric, 0), coalesce((s->>'owed')::numeric, 0)
  from jsonb_array_elements(p_shares) s;

  return v_expense;
end;
$$;

create or replace function public.delete_group_expense(p_expense_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_group uuid;
begin
  select group_id into v_group from public.group_expenses where id = p_expense_id;
  if v_group is null or not private.is_group_member(v_group) then
    raise exception 'Expense not found' using errcode = '42501';
  end if;
  delete from public.group_expenses where id = p_expense_id;
end;
$$;

-- Any member can record a payment between two members (as in Splitwise).
create or replace function public.record_settlement(
  p_group_id uuid, p_from_user uuid, p_to_user uuid, p_amount numeric)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_id uuid;
begin
  if not private.is_group_member(p_group_id) then
    raise exception 'Group not found' using errcode = '42501';
  end if;
  if (select count(*) from public.group_members
      where group_id = p_group_id and user_id in (p_from_user, p_to_user)) <> 2 then
    raise exception 'Both people must be members of the group' using errcode = '22023';
  end if;
  insert into public.settlements (group_id, from_user, to_user, amount, created_by)
  values (p_group_id, p_from_user, p_to_user, p_amount, (select auth.uid()))
  returning id into v_id;
  return v_id;
end;
$$;

-- Only signed-in users may call the write functions.
revoke execute on function public.create_group(text, text[]) from public, anon;
revoke execute on function public.add_group_member(uuid, text) from public, anon;
revoke execute on function public.create_group_expense(uuid, text, numeric, text, text, jsonb, date, uuid) from public, anon;
revoke execute on function public.delete_group_expense(uuid) from public, anon;
revoke execute on function public.record_settlement(uuid, uuid, uuid, numeric) from public, anon;
grant execute on function public.create_group(text, text[]) to authenticated;
grant execute on function public.add_group_member(uuid, text) to authenticated;
grant execute on function public.create_group_expense(uuid, text, numeric, text, text, jsonb, date, uuid) to authenticated;
grant execute on function public.delete_group_expense(uuid) to authenticated;
grant execute on function public.record_settlement(uuid, uuid, uuid, numeric) to authenticated;
