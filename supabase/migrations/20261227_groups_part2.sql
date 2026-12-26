-- SmartSpend AI — groups, part 2. Run AFTER 20261226_groups.sql.
--
-- Adds
--   * invites: adding someone by email always creates a pending invite that
--     they accept in their own app. Works for people without an account yet
--     (they see it after signing up), and the inviter can't tell whether an
--     email is registered. Invites match the verified login email in
--     auth.users, never the user-editable profiles.email.
--   * leaving a group / removing someone (only with a zero balance)
--   * editing an expense, and storing the split as entered (split_input) so
--     the app can reopen it
--   * itemized receipt splits (split_type 'itemized')
--   * a per-group "simplify debts" switch
--   * in-app notifications for group activity
--   * display names: profiles.full_name is now the only column users can edit
--
-- Replaces from part 1: add_group_member, private.user_id_for_email and the
-- old 8-argument create_group_expense.

-- ------------------------------------------------------------------
-- Profiles: users may only change their display name.
-- (Part 1 allowed updating every column, including email.)
-- ------------------------------------------------------------------

revoke update on public.profiles from anon, authenticated;
grant update (full_name) on public.profiles to authenticated;
alter table public.profiles
  add constraint profiles_full_name_length check (full_name is null or length(full_name) <= 60);

-- ------------------------------------------------------------------
-- Schema changes
-- ------------------------------------------------------------------

alter table public.groups add column simplify_debts boolean not null default true;

alter table public.group_expenses add column split_input jsonb;
alter table public.group_expenses add column updated_at timestamptz;
alter table public.group_expenses drop constraint group_expenses_split_type_check;
alter table public.group_expenses add constraint group_expenses_split_type_check
  check (split_type in ('equal', 'exact', 'percent', 'shares', 'itemized'));

create table public.group_invites (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups(id) on delete cascade,
  email text not null check (email ~ '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$'),
  invited_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now()
);
create unique index group_invites_group_email_key on public.group_invites (group_id, lower(email));
create index group_invites_email_idx on public.group_invites (lower(email));
create index group_invites_invited_by_idx on public.group_invites (invited_by);

create table public.notifications (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  group_id uuid references public.groups(id) on delete cascade,
  actor_id uuid references auth.users(id) on delete set null,
  message text not null,
  created_at timestamptz not null default now(),
  read_at timestamptz
);
create index notifications_user_created_idx on public.notifications (user_id, created_at desc);
create index notifications_unread_idx on public.notifications (user_id) where read_at is null;
create index notifications_group_id_idx on public.notifications (group_id);
create index notifications_actor_id_idx on public.notifications (actor_id);

alter table public.group_invites enable row level security;
alter table public.notifications enable row level security;

create policy "members can view group invites" on public.group_invites
  for select to authenticated
  using ((select private.is_group_member(group_id)));

create policy "users can view own notifications" on public.notifications
  for select to authenticated
  using ((select auth.uid()) = user_id);

-- ------------------------------------------------------------------
-- Drop part-1 functions that are replaced
-- ------------------------------------------------------------------

drop function if exists public.add_group_member(uuid, text);
drop function if exists private.user_id_for_email(text);
drop function if exists public.create_group_expense(uuid, text, numeric, text, text, jsonb, date, uuid);

-- ------------------------------------------------------------------
-- Private helpers (not exposed through the API)
-- ------------------------------------------------------------------

-- The caller's verified login email, lower-cased; null if unverified.
create or replace function private.my_email()
returns text
language sql
stable
security definer
set search_path = ''
as $$
  select lower(email) from auth.users
  where id = (select auth.uid()) and email_confirmed_at is not null;
$$;

create or replace function private.display_name(p_user_id uuid)
returns text
language sql
stable
security definer
set search_path = ''
as $$
  select coalesce(nullif(btrim(p.full_name), ''), split_part(u.email, '@', 1), 'Someone')
  from auth.users u left join public.profiles p on p.id = u.id
  where u.id = p_user_id;
$$;

create or replace function private.money(p numeric)
returns text
language sql
immutable
set search_path = ''
as $$ select '₹' || to_char(p, 'FM999999999990.00') $$;

-- Notify every current member except the caller.
create or replace function private.notify_group(p_group_id uuid, p_message text)
returns void
language sql
security definer
set search_path = ''
as $$
  insert into public.notifications (user_id, group_id, actor_id, message)
  select m.user_id, p_group_id, (select auth.uid()), p_message
  from public.group_members m
  where m.group_id = p_group_id and m.user_id <> (select auth.uid());
$$;

create or replace function private.member_balance(p_group_id uuid, p_user_id uuid)
returns numeric
language sql
stable
security definer
set search_path = ''
as $$
  select
    coalesce((select sum(s.paid - s.owed) from public.expense_shares s
              join public.group_expenses e on e.id = s.expense_id
              where e.group_id = p_group_id and s.user_id = p_user_id), 0)
  + coalesce((select sum(amount) from public.settlements
              where group_id = p_group_id and from_user = p_user_id), 0)
  - coalesce((select sum(amount) from public.settlements
              where group_id = p_group_id and to_user = p_user_id), 0);
$$;

-- Raise unless shares are for current members and paid/owed each sum to the amount.
create or replace function private.check_shares(p_group_id uuid, p_amount numeric, p_shares jsonb)
returns void
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_paid numeric;
  v_owed numeric;
begin
  if p_amount is null or p_amount <= 0 then
    raise exception 'Amount must be more than zero' using errcode = '22023';
  end if;
  if jsonb_typeof(p_shares) is distinct from 'array' or jsonb_array_length(p_shares) = 0 then
    raise exception 'Shares are required' using errcode = '22023';
  end if;
  select coalesce(sum((s->>'paid')::numeric), 0), coalesce(sum((s->>'owed')::numeric), 0)
    into v_paid, v_owed
  from jsonb_array_elements(p_shares) s;
  if v_paid <> p_amount or v_owed <> p_amount then
    raise exception 'Shares must add up to the amount (paid %, owed %, amount %)',
      v_paid, v_owed, p_amount using errcode = '22023';
  end if;
  if exists (
    select 1 from jsonb_array_elements(p_shares) s
    where not exists (select 1 from public.group_members m
                      where m.group_id = p_group_id and m.user_id = (s->>'user_id')::uuid)) then
    raise exception 'Everyone in the split must be a member of the group' using errcode = '22023';
  end if;
end;
$$;

-- Editing or deleting an expense that involves someone who has left would
-- change a balance they can no longer settle, so it isn't allowed.
create or replace function private.check_no_former_members(p_expense_id uuid)
returns void
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  if exists (
    select 1 from public.expense_shares s
    join public.group_expenses e on e.id = s.expense_id
    where s.expense_id = p_expense_id
      and not exists (select 1 from public.group_members m
                      where m.group_id = e.group_id and m.user_id = s.user_id)) then
    raise exception 'This expense involves someone who has left the group, so it can''t be changed'
      using errcode = '22023';
  end if;
end;
$$;

revoke execute on function private.my_email() from public;
revoke execute on function private.display_name(uuid) from public;
revoke execute on function private.notify_group(uuid, text) from public;
revoke execute on function private.member_balance(uuid, uuid) from public;
revoke execute on function private.check_shares(uuid, numeric, jsonb) from public;
revoke execute on function private.check_no_former_members(uuid) from public;

-- ------------------------------------------------------------------
-- Invites
-- ------------------------------------------------------------------

create or replace function public.invite_to_group(p_group_id uuid, p_email text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_email text := lower(btrim(p_email));
  v_invitee uuid;
begin
  if not private.is_group_member(p_group_id) then
    raise exception 'Group not found' using errcode = '42501';
  end if;
  if v_email !~ '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$' then
    raise exception 'Enter a valid email address' using errcode = '22023';
  end if;
  -- members are already visible to the caller, so saying so leaks nothing
  if exists (select 1 from public.group_members m join auth.users u on u.id = m.user_id
             where m.group_id = p_group_id and lower(u.email) = v_email) then
    raise exception '% is already in this group', v_email using errcode = '23505';
  end if;

  insert into public.group_invites (group_id, email, invited_by)
  values (p_group_id, v_email, (select auth.uid()))
  on conflict do nothing;

  -- if they already have a verified account, put it in their inbox too
  select id into v_invitee from auth.users
  where lower(email) = v_email and email_confirmed_at is not null;
  if v_invitee is not null and found then
    insert into public.notifications (user_id, group_id, actor_id, message)
    values (v_invitee, p_group_id, (select auth.uid()),
            private.display_name((select auth.uid())) || ' invited you to '
            || (select name from public.groups where id = p_group_id));
  end if;
end;
$$;

-- Same signature as part 1; now members other than the creator are invited.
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
    if btrim(v_email) <> '' and lower(btrim(v_email)) is distinct from private.my_email() then
      perform public.invite_to_group(v_group, v_email);
    end if;
  end loop;
  return v_group;
end;
$$;

create or replace function public.cancel_invite(p_invite_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_group uuid;
begin
  select group_id into v_group from public.group_invites where id = p_invite_id;
  if v_group is null or not private.is_group_member(v_group) then
    raise exception 'Invite not found' using errcode = '42501';
  end if;
  delete from public.group_invites where id = p_invite_id;
end;
$$;

-- Invites addressed to the caller's verified email.
create or replace function public.my_invites()
returns table (id uuid, group_id uuid, group_name text, invited_by_name text,
               member_count bigint, created_at timestamptz)
language sql
stable
security definer
set search_path = ''
as $$
  select i.id, i.group_id, g.name, private.display_name(i.invited_by),
         (select count(*) from public.group_members m where m.group_id = i.group_id),
         i.created_at
  from public.group_invites i
  join public.groups g on g.id = i.group_id
  where lower(i.email) = private.my_email()
    and not exists (select 1 from public.group_members m
                    where m.group_id = i.group_id and m.user_id = (select auth.uid()))
  order by i.created_at desc;
$$;

create or replace function public.respond_to_invite(p_invite_id uuid, p_accept boolean)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_group uuid;
  v_email text := private.my_email();
begin
  select group_id into v_group from public.group_invites
  where id = p_invite_id and lower(email) = v_email;
  if v_group is null or v_email is null then
    raise exception 'Invite not found' using errcode = '42501';
  end if;
  if p_accept then
    insert into public.group_members (group_id, user_id)
    values (v_group, (select auth.uid())) on conflict do nothing;
    perform private.notify_group(v_group,
      private.display_name((select auth.uid())) || ' joined '
      || (select name from public.groups where id = v_group));
  end if;
  delete from public.group_invites where group_id = v_group and lower(email) = v_email;
  return v_group;
end;
$$;

-- ------------------------------------------------------------------
-- Members
-- ------------------------------------------------------------------

-- Everyone who appears in the group, current or former, with names and
-- verified emails (from auth.users, which users can't edit).
create or replace function public.group_people(p_group_id uuid)
returns table (user_id uuid, name text, email text, is_member boolean, joined_at timestamptz)
language plpgsql
stable
security definer
set search_path = ''
as $$
begin
  if not private.is_group_member(p_group_id) then
    raise exception 'Group not found' using errcode = '42501';
  end if;
  return query
  with ids as (
    select m.user_id from public.group_members m where m.group_id = p_group_id
    union
    select s.user_id from public.expense_shares s
      join public.group_expenses e on e.id = s.expense_id where e.group_id = p_group_id
    union
    select t.from_user from public.settlements t where t.group_id = p_group_id
    union
    select t.to_user from public.settlements t where t.group_id = p_group_id
  )
  select ids.user_id, private.display_name(ids.user_id), u.email::text,
         m.user_id is not null, m.joined_at
  from ids
  join auth.users u on u.id = ids.user_id
  left join public.group_members m on m.group_id = p_group_id and m.user_id = ids.user_id
  order by m.joined_at nulls last, 2;
end;
$$;

-- Leave (p_user_id = caller) or remove someone. Their balance must be zero.
-- The last member leaving deletes the group.
create or replace function public.remove_group_member(p_group_id uuid, p_user_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := (select auth.uid());
  v_balance numeric;
  v_name text := private.display_name(p_user_id);
  v_group_name text;
begin
  if not private.is_group_member(p_group_id) then
    raise exception 'Group not found' using errcode = '42501';
  end if;
  if not exists (select 1 from public.group_members
                 where group_id = p_group_id and user_id = p_user_id) then
    raise exception 'That person isn''t in this group' using errcode = '22023';
  end if;
  v_balance := private.member_balance(p_group_id, p_user_id);
  if v_balance <> 0 then
    raise exception '% % % in this group. Settle up first.',
      case when p_user_id = v_uid then 'You' else v_name end,
      case when v_balance > 0 then (case when p_user_id = v_uid then 'are' else 'is' end) || ' owed'
           else (case when p_user_id = v_uid then 'owe' else 'owes' end) end,
      private.money(abs(v_balance))
      using errcode = '22023';
  end if;

  select name into v_group_name from public.groups where id = p_group_id;
  delete from public.group_members where group_id = p_group_id and user_id = p_user_id;

  if not exists (select 1 from public.group_members where group_id = p_group_id) then
    delete from public.groups where id = p_group_id;
    return;
  end if;
  if p_user_id = v_uid then
    perform private.notify_group(p_group_id, v_name || ' left ' || v_group_name);
  else
    perform private.notify_group(p_group_id,
      private.display_name(v_uid) || ' removed ' || v_name || ' from ' || v_group_name);
    insert into public.notifications (user_id, group_id, actor_id, message)
    values (p_user_id, null, v_uid,
            private.display_name(v_uid) || ' removed you from ' || v_group_name);
  end if;
end;
$$;

create or replace function public.set_group_simplify(p_group_id uuid, p_enabled boolean)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  if not private.is_group_member(p_group_id) then
    raise exception 'Group not found' using errcode = '42501';
  end if;
  update public.groups set simplify_debts = p_enabled where id = p_group_id;
  perform private.notify_group(p_group_id,
    private.display_name((select auth.uid())) || ' turned '
    || case when p_enabled then 'on' else 'off' end || ' simplify debts in '
    || (select name from public.groups where id = p_group_id));
end;
$$;

-- ------------------------------------------------------------------
-- Expenses (replacing part 1's create; adding update)
-- ------------------------------------------------------------------

create or replace function public.create_group_expense(
  p_group_id uuid,
  p_title text,
  p_amount numeric,
  p_category text,
  p_split_type text,
  p_shares jsonb,
  p_split_input jsonb default null,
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
begin
  if not private.is_group_member(p_group_id) then
    raise exception 'Group not found' using errcode = '42501';
  end if;
  perform private.check_shares(p_group_id, p_amount, p_shares);
  if p_receipt_id is not null and not exists (
    select 1 from public.receipts where id = p_receipt_id and user_id = v_uid) then
    raise exception 'Receipt not found' using errcode = '42501';
  end if;

  insert into public.group_expenses
    (group_id, title, amount, category, split_type, split_input, receipt_id, expense_date, created_by)
  values
    (p_group_id, btrim(p_title), p_amount, coalesce(nullif(btrim(p_category), ''), 'Other'),
     p_split_type, p_split_input, p_receipt_id, coalesce(p_expense_date, current_date), v_uid)
  returning id into v_expense;

  insert into public.expense_shares (expense_id, user_id, paid, owed)
  select v_expense, (s->>'user_id')::uuid,
         coalesce((s->>'paid')::numeric, 0), coalesce((s->>'owed')::numeric, 0)
  from jsonb_array_elements(p_shares) s;

  perform private.notify_group(p_group_id,
    private.display_name(v_uid) || ' added "' || btrim(p_title) || '" ('
    || private.money(p_amount) || ') in ' || (select name from public.groups where id = p_group_id));
  return v_expense;
end;
$$;

create or replace function public.update_group_expense(
  p_expense_id uuid,
  p_title text,
  p_amount numeric,
  p_category text,
  p_split_type text,
  p_shares jsonb,
  p_split_input jsonb default null,
  p_expense_date date default null
)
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
  perform private.check_no_former_members(p_expense_id);
  perform private.check_shares(v_group, p_amount, p_shares);

  update public.group_expenses set
    title = btrim(p_title),
    amount = p_amount,
    category = coalesce(nullif(btrim(p_category), ''), 'Other'),
    split_type = p_split_type,
    split_input = p_split_input,
    expense_date = coalesce(p_expense_date, expense_date),
    updated_at = now()
  where id = p_expense_id;

  delete from public.expense_shares where expense_id = p_expense_id;
  insert into public.expense_shares (expense_id, user_id, paid, owed)
  select p_expense_id, (s->>'user_id')::uuid,
         coalesce((s->>'paid')::numeric, 0), coalesce((s->>'owed')::numeric, 0)
  from jsonb_array_elements(p_shares) s;

  perform private.notify_group(v_group,
    private.display_name((select auth.uid())) || ' edited "' || btrim(p_title) || '" in '
    || (select name from public.groups where id = v_group));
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
  v_title text;
begin
  select group_id, title into v_group, v_title from public.group_expenses where id = p_expense_id;
  if v_group is null or not private.is_group_member(v_group) then
    raise exception 'Expense not found' using errcode = '42501';
  end if;
  perform private.check_no_former_members(p_expense_id);
  delete from public.group_expenses where id = p_expense_id;
  perform private.notify_group(v_group,
    private.display_name((select auth.uid())) || ' deleted "' || v_title || '" from '
    || (select name from public.groups where id = v_group));
end;
$$;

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
  perform private.notify_group(p_group_id,
    private.display_name((select auth.uid())) || ' recorded: ' || private.display_name(p_from_user)
    || ' paid ' || private.display_name(p_to_user) || ' ' || private.money(p_amount));
  return v_id;
end;
$$;

-- ------------------------------------------------------------------
-- Notifications
-- ------------------------------------------------------------------

create or replace function public.mark_notifications_read()
returns void
language sql
security definer
set search_path = ''
as $$
  update public.notifications set read_at = now()
  where user_id = (select auth.uid()) and read_at is null;
$$;

-- ------------------------------------------------------------------
-- Grants: signed-in users only
-- ------------------------------------------------------------------

do $$
declare
  f text;
begin
  foreach f in array array[
    'public.create_group(text, text[])',
    'public.invite_to_group(uuid, text)',
    'public.cancel_invite(uuid)',
    'public.my_invites()',
    'public.respond_to_invite(uuid, boolean)',
    'public.group_people(uuid)',
    'public.remove_group_member(uuid, uuid)',
    'public.set_group_simplify(uuid, boolean)',
    'public.create_group_expense(uuid, text, numeric, text, text, jsonb, jsonb, date, uuid)',
    'public.update_group_expense(uuid, text, numeric, text, text, jsonb, jsonb, date)',
    'public.delete_group_expense(uuid)',
    'public.record_settlement(uuid, uuid, uuid, numeric)',
    'public.mark_notifications_read()'
  ] loop
    execute format('revoke execute on function %s from public, anon', f);
    execute format('grant execute on function %s to authenticated', f);
  end loop;
end $$;
