-- ARVIO-Local: personal Supabase bootstrap for a NEW project.
-- Run once in the Supabase SQL Editor as the project administrator.
-- No service_role keys, Netlify, public tables or anonymous account data.
begin;

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  email text,
  trakt_token jsonb,
  addons text,
  default_subtitle text,
  auto_play_next boolean,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.watch_history (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  profile_id text not null default 'default',
  media_type text not null check (media_type in ('movie','tv')),
  show_tmdb_id integer not null,
  show_trakt_id integer,
  season integer,
  episode integer,
  trakt_episode_id integer,
  tmdb_episode_id integer,
  progress real not null default 0,
  position_seconds bigint not null default 0,
  duration_seconds bigint not null default 0,
  paused_at timestamptz,
  updated_at timestamptz not null default now(),
  source text not null default 'arvio',
  title text,
  episode_title text,
  backdrop_path text,
  poster_path text,
  stream_key text,
  stream_addon_id text,
  stream_title text,
  created_at timestamptz not null default now(),
  -- Movies have NULL season/episode, and must still upsert to the same row.
  unique nulls not distinct (user_id, profile_id, media_type, show_tmdb_id, season, episode, source)
);

create table if not exists public.watched_movies (
  user_id uuid not null references auth.users(id) on delete cascade,
  profile_id text not null default 'default',
  tmdb_id integer not null,
  trakt_id integer,
  watched_at timestamptz not null default now(),
  primary key (user_id, profile_id, tmdb_id)
);

create table if not exists public.watched_episodes (
  user_id uuid not null references auth.users(id) on delete cascade,
  profile_id text not null default 'default',
  tmdb_id integer not null,
  season integer not null,
  episode integer not null,
  trakt_episode_id integer,
  tmdb_episode_id integer,
  show_trakt_id integer,
  watched boolean not null default true,
  watched_at timestamptz not null default now(),
  source text,
  updated_at timestamptz not null default now(),
  primary key (user_id, profile_id, tmdb_id, season, episode)
);

create table if not exists public.watchlist (
  user_id uuid not null references auth.users(id) on delete cascade,
  tmdb_id integer not null,
  media_type text not null check (media_type in ('movie','tv')),
  added_at timestamptz not null default now(),
  primary key (user_id, tmdb_id, media_type)
);

create table if not exists public.episode_progress (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  tmdb_id integer not null,
  media_type text not null check (media_type in ('movie','tv')),
  season integer,
  episode integer,
  trakt_id integer,
  show_trakt_id integer,
  progress real not null default 0,
  position_seconds bigint not null default 0,
  duration_seconds bigint not null default 0,
  paused_at timestamptz,
  last_updated_at timestamptz not null default now(),
  source text,
  title text,
  episode_title text,
  backdrop_path text,
  poster_path text,
  unique nulls not distinct (user_id, tmdb_id, media_type, season, episode)
);

create table if not exists public.account_sync_state (
  user_id uuid primary key references auth.users(id) on delete cascade,
  payload text not null,
  updated_at timestamptz not null default now()
);

create index if not exists watch_history_stream_key_idx on public.watch_history(user_id, stream_key);
create index if not exists episode_progress_user_updated_idx on public.episode_progress(user_id, last_updated_at desc);


-- Adapted from supabase/migrations/20260215_user_settings.sql
-- User-scoped settings editable from the web (Framer) and usable by TV/mobile clients.
-- This complements account_sync_state (full snapshot) with a simpler structured entrypoint.

create table if not exists public.user_settings (
  user_id uuid primary key references auth.users(id) on delete cascade,
  settings jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create or replace function public.set_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

drop trigger if exists user_settings_set_updated_at on public.user_settings;
create trigger user_settings_set_updated_at
before update on public.user_settings
for each row execute function public.set_updated_at();

alter table public.user_settings enable row level security;
alter table public.user_settings force row level security;

do $$
begin
  if not exists (
    select 1
    from pg_policies
    where schemaname = 'public'
      and tablename = 'user_settings'
      and policyname = 'users_manage_own_user_settings'
  ) then
    create policy users_manage_own_user_settings
      on public.user_settings
      for all
      to authenticated
      using ((select auth.uid()) = user_id)
      with check ((select auth.uid()) = user_id);
  end if;
end $$;


-- Adapted from supabase/migrations/20260425_profile_realtime_sync.sql
-- Profile-scoped realtime sync tables.
-- account_sync_state remains as a backward-compatible snapshot/backup path.

create table if not exists public.profile_settings (
  user_id uuid not null references auth.users(id) on delete cascade,
  profile_id text not null,
  settings jsonb not null default '{}'::jsonb,
  revision bigint not null default 0,
  device_id text,
  updated_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  primary key (user_id, profile_id)
);

create table if not exists public.profile_addons (
  user_id uuid not null references auth.users(id) on delete cascade,
  profile_id text not null,
  addon_id text not null,
  payload jsonb not null default '{}'::jsonb,
  sort_index integer not null default 0,
  is_inherited boolean not null default false,
  inherited_from_profile_id text,
  revision bigint not null default 0,
  device_id text,
  deleted_at timestamptz,
  updated_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  primary key (user_id, profile_id, addon_id)
);

create table if not exists public.profile_catalogs (
  user_id uuid not null references auth.users(id) on delete cascade,
  profile_id text not null,
  catalog_id text not null,
  payload jsonb not null default '{}'::jsonb,
  sort_index integer not null default 0,
  revision bigint not null default 0,
  device_id text,
  deleted_at timestamptz,
  updated_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  primary key (user_id, profile_id, catalog_id)
);

create table if not exists public.profile_iptv_state (
  user_id uuid not null references auth.users(id) on delete cascade,
  profile_id text not null,
  state jsonb not null default '{}'::jsonb,
  revision bigint not null default 0,
  device_id text,
  updated_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  primary key (user_id, profile_id)
);

create table if not exists public.profile_sync_events (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  profile_id text,
  scope text not null,
  entity_id text,
  op text not null check (op in ('upsert','delete','snapshot')),
  revision bigint not null default 0,
  device_id text,
  created_at timestamptz not null default now()
);

alter table public.watch_history
  add column if not exists profile_id text;

alter table public.watched_movies
  add column if not exists profile_id text;

alter table public.watched_episodes
  add column if not exists profile_id text;

update public.watch_history
set profile_id = 'default'
where profile_id is null;

update public.watched_movies
set profile_id = 'default'
where profile_id is null;

update public.watched_episodes
set profile_id = 'default'
where profile_id is null;

create index if not exists profile_settings_user_updated_idx
  on public.profile_settings (user_id, updated_at desc);
create index if not exists profile_addons_user_profile_updated_idx
  on public.profile_addons (user_id, profile_id, updated_at desc);
create index if not exists profile_catalogs_user_profile_updated_idx
  on public.profile_catalogs (user_id, profile_id, updated_at desc);
create index if not exists profile_iptv_state_user_updated_idx
  on public.profile_iptv_state (user_id, updated_at desc);
create index if not exists profile_sync_events_user_created_idx
  on public.profile_sync_events (user_id, created_at desc);
create index if not exists watch_history_user_profile_updated_idx
  on public.watch_history (user_id, profile_id, updated_at desc);
create index if not exists watched_movies_user_profile_idx
  on public.watched_movies (user_id, profile_id, tmdb_id);
create index if not exists watched_episodes_user_profile_idx
  on public.watched_episodes (user_id, profile_id, tmdb_id, season, episode);

do $$
declare
  sync_table_name text;
begin
  foreach sync_table_name in array array[
    'profile_settings',
    'profile_addons',
    'profile_catalogs',
    'profile_iptv_state',
    'profile_sync_events'
  ]
  loop
    execute format('alter table public.%I enable row level security', sync_table_name);
    execute format('alter table public.%I force row level security', sync_table_name);

    if not exists (
      select 1
      from pg_policies
      where schemaname = 'public'
        and tablename = sync_table_name
        and policyname = 'users_manage_own_' || sync_table_name
    ) then
      execute format(
        'create policy %I on public.%I for all to authenticated using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id)',
        'users_manage_own_' || sync_table_name,
        sync_table_name
      );
    end if;
  end loop;
end $$;

do $$
declare
  legacy_constraint record;
begin
  for legacy_constraint in
    select c.conname
    from pg_constraint c
    join pg_class t on t.oid = c.conrelid
    join pg_namespace n on n.oid = t.relnamespace
    where n.nspname = 'public'
      and t.relname = 'watched_movies'
      and c.contype in ('u', 'p')
      and (
        select array_agg(a.attname::text order by a.attname::text)
        from unnest(c.conkey) key(attnum)
        join pg_attribute a on a.attrelid = t.oid and a.attnum = key.attnum
      ) = array['tmdb_id','user_id']
  loop
    execute format('alter table public.watched_movies drop constraint %I', legacy_constraint.conname);
  end loop;

  for legacy_constraint in
    select c.conname
    from pg_constraint c
    join pg_class t on t.oid = c.conrelid
    join pg_namespace n on n.oid = t.relnamespace
    where n.nspname = 'public'
      and t.relname = 'watched_episodes'
      and c.contype in ('u', 'p')
      and (
        select array_agg(a.attname::text order by a.attname::text)
        from unnest(c.conkey) key(attnum)
        join pg_attribute a on a.attrelid = t.oid and a.attnum = key.attnum
      ) = array['episode','season','tmdb_id','user_id']
  loop
    execute format('alter table public.watched_episodes drop constraint %I', legacy_constraint.conname);
  end loop;
end $$;

create unique index if not exists watched_movies_user_profile_tmdb_uidx
  on public.watched_movies (user_id, profile_id, tmdb_id);

create unique index if not exists watched_episodes_user_profile_episode_uidx
  on public.watched_episodes (user_id, profile_id, tmdb_id, season, episode);

create or replace function public.bump_profile_sync_revision()
returns trigger
language plpgsql
as $$
begin
  new.revision = coalesce(old.revision, 0) + 1;
  new.updated_at = now();
  return new;
end;
$$;

drop trigger if exists profile_settings_bump_revision on public.profile_settings;
create trigger profile_settings_bump_revision
before update on public.profile_settings
for each row execute function public.bump_profile_sync_revision();

drop trigger if exists profile_addons_bump_revision on public.profile_addons;
create trigger profile_addons_bump_revision
before update on public.profile_addons
for each row execute function public.bump_profile_sync_revision();

drop trigger if exists profile_catalogs_bump_revision on public.profile_catalogs;
create trigger profile_catalogs_bump_revision
before update on public.profile_catalogs
for each row execute function public.bump_profile_sync_revision();

drop trigger if exists profile_iptv_state_bump_revision on public.profile_iptv_state;
create trigger profile_iptv_state_bump_revision
before update on public.profile_iptv_state
for each row execute function public.bump_profile_sync_revision();

do $$
declare
  sync_table_name text;
begin
  foreach sync_table_name in array array[
    'account_sync_state',
    'watch_history',
    'watched_movies',
    'watched_episodes',
    'watchlist',
    'profile_settings',
    'profile_addons',
    'profile_catalogs',
    'profile_iptv_state',
    'profile_sync_events'
  ]
  loop
    if exists (select 1 from pg_publication where pubname = 'supabase_realtime')
       and not exists (
        select 1
        from pg_publication_tables
        where pubname = 'supabase_realtime'
          and schemaname = 'public'
          and tablename = sync_table_name
      ) then
      execute format('alter publication supabase_realtime add table public.%I', sync_table_name);
    end if;
  end loop;
end $$;

-- Adapted from supabase/migrations/20260501_profile_sync_state.sql
-- Scope Trakt sync_state per ARVIO profile so profiles with separate Trakt
-- accounts do not share last-activity cursors or sync progress.

create table if not exists public.sync_state (
  user_id uuid not null references auth.users(id) on delete cascade,
  profile_id text not null default 'default',
  last_sync_at timestamptz,
  last_full_sync_at timestamptz,
  last_trakt_activities text,
  last_trakt_activities_json text,
  movies_synced integer not null default 0,
  episodes_synced integer not null default 0,
  sync_in_progress boolean not null default false,
  last_error text,
  updated_at timestamptz not null default now(),
  primary key (user_id, profile_id)
);

alter table if exists public.sync_state
  add column if not exists profile_id text;

update public.sync_state
set profile_id = 'default'
where profile_id is null;

alter table if exists public.sync_state
  alter column profile_id set default 'default';

alter table if exists public.sync_state
  alter column profile_id set not null;

do $$
declare
  legacy_constraint record;
begin
  for legacy_constraint in
    select c.conname
    from pg_constraint c
    join pg_class t on t.oid = c.conrelid
    join pg_namespace n on n.oid = t.relnamespace
    where n.nspname = 'public'
      and t.relname = 'sync_state'
      and c.contype in ('u', 'p')
      and (
        select array_agg(a.attname::text order by a.attname::text)
        from unnest(c.conkey) key(attnum)
        join pg_attribute a on a.attrelid = t.oid and a.attnum = key.attnum
      ) = array['user_id']
  loop
    execute format('alter table public.sync_state drop constraint %I', legacy_constraint.conname);
  end loop;
end $$;

create unique index if not exists sync_state_user_profile_uidx
  on public.sync_state (user_id, profile_id);

create index if not exists sync_state_user_profile_updated_idx
  on public.sync_state (user_id, profile_id, updated_at desc);

-- Adapted from supabase/migrations/20260608_user_settings_realtime.sql
-- user_settings is used as a cloud-sync fallback mirror when account_sync_state
-- cannot be written, so realtime must publish it too.
do $$
begin
  if exists (select 1 from pg_publication where pubname = 'supabase_realtime')
     and not exists (
      select 1
      from pg_publication_tables
      where pubname = 'supabase_realtime'
        and schemaname = 'public'
        and tablename = 'user_settings'
    ) then
    alter publication supabase_realtime add table public.user_settings;
  end if;
end $$;

-- Adapted from supabase/migrations/20260618_account_delta_sync.sql
-- Cloud sync foundation for ARVIO.
--
-- Keep the legacy account_sync_state full snapshot for old clients, but add
-- small row-based current state + append-only delta events so newer clients can
-- pull only the changes since their last cursor.

create table if not exists public.account_sync_items (
  user_id uuid not null references auth.users(id) on delete cascade,
  scope text not null,
  profile_id text not null default '',
  entity_key text not null,
  payload jsonb not null default '{}'::jsonb,
  deleted_at timestamptz,
  version bigint not null default 1,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  primary key (user_id, scope, profile_id, entity_key)
);

create index if not exists idx_account_sync_items_user_scope_updated
  on public.account_sync_items(user_id, scope, updated_at desc);

create table if not exists public.account_sync_delta_events (
  event_id bigserial primary key,
  user_id uuid not null references auth.users(id) on delete cascade,
  scope text not null,
  profile_id text not null default '',
  entity_key text not null,
  operation text not null check (operation in ('upsert', 'delete')),
  payload jsonb,
  item_version bigint not null default 1,
  created_at timestamptz not null default now()
);

create index if not exists idx_account_sync_delta_events_user_event
  on public.account_sync_delta_events(user_id, event_id);

create index if not exists idx_account_sync_delta_events_user_scope_event
  on public.account_sync_delta_events(user_id, scope, event_id);

alter table public.account_sync_items enable row level security;
alter table public.account_sync_items force row level security;

alter table public.account_sync_delta_events enable row level security;
alter table public.account_sync_delta_events force row level security;

do $$
begin
  if not exists (
    select 1 from pg_policies
    where schemaname = 'public'
      and tablename = 'account_sync_items'
      and policyname = 'users_manage_own_account_sync_items'
  ) then
    create policy users_manage_own_account_sync_items
      on public.account_sync_items
      for all
      to authenticated
      using ((select auth.uid()) = user_id)
      with check ((select auth.uid()) = user_id);
  end if;

  if not exists (
    select 1 from pg_policies
    where schemaname = 'public'
      and tablename = 'account_sync_delta_events'
      and policyname = 'users_read_own_account_sync_delta_events'
  ) then
    create policy users_read_own_account_sync_delta_events
      on public.account_sync_delta_events
      for select
      to authenticated
      using ((select auth.uid()) = user_id);
  end if;
end $$;

create or replace function public.account_sync_profile_count(p_payload jsonb)
returns integer
language sql
immutable
as $$
  select case
    when jsonb_typeof(p_payload -> 'profiles') = 'array'
      then jsonb_array_length(p_payload -> 'profiles')
    else null
  end;
$$;

create or replace function public.account_sync_scoped_coverage(p_payload jsonb)
returns integer
language plpgsql
immutable
as $$
declare
  v_profile_ids text[] := array[]::text[];
  v_key text;
  v_count integer := 0;
  v_profile_id text;
  v_obj jsonb;
begin
  if jsonb_typeof(p_payload -> 'profiles') <> 'array' then
    return 0;
  end if;

  select coalesce(array_agg(profile ->> 'id'), array[]::text[])
    into v_profile_ids
  from jsonb_array_elements(p_payload -> 'profiles') as profile
  where coalesce(profile ->> 'id', '') <> '';

  if coalesce(array_length(v_profile_ids, 1), 0) = 0 then
    return 0;
  end if;

  foreach v_key in array array[
    'profileSettingsById',
    'addonsByProfile',
    'catalogsByProfile',
    'hiddenPreinstalledByProfile',
    'hiddenAddonByProfile',
    'hiddenHomeServerByProfile',
    'iptvByProfile',
    'watchlistByProfile'
  ] loop
    v_obj := p_payload -> v_key;
    if jsonb_typeof(v_obj) = 'object' then
      foreach v_profile_id in array v_profile_ids loop
        if v_obj ? v_profile_id then
          v_count := v_count + 1;
        end if;
      end loop;
    end if;
  end loop;

  return v_count;
end;
$$;

create or replace function public.account_sync_restore_rank(p_payload jsonb)
returns integer
language plpgsql
immutable
as $$
declare
  v_profile_count integer := public.account_sync_profile_count(p_payload);
  v_has_full_shape boolean := false;
  v_has_configured_state boolean := false;
begin
  v_has_full_shape :=
    p_payload ? 'profileSettingsById' or
    p_payload ? 'addonsByProfile' or
    p_payload ? 'catalogsByProfile' or
    p_payload ? 'iptvByProfile' or
    p_payload ? 'watchlistByProfile';

  v_has_configured_state :=
    (
      case
        when jsonb_typeof(p_payload -> 'addons') = 'array'
          then jsonb_array_length(p_payload -> 'addons') > 0
        else false
      end
    ) or
    coalesce(p_payload ->> 'iptvM3uUrl', '') <> '' or
    public.account_sync_scoped_coverage(p_payload) > 0;

  if v_profile_count is not null and v_profile_count <= 0 then
    return 0;
  elsif v_profile_count is not null and v_profile_count > 1 and v_has_full_shape then
    return 80;
  elsif v_profile_count is not null and v_profile_count > 1 then
    return 70;
  elsif v_has_configured_state and v_has_full_shape then
    return 50;
  elsif v_has_configured_state then
    return 40;
  elsif v_profile_count is null and v_has_full_shape then
    return 30;
  elsif v_profile_count is null then
    return 20;
  else
    return 10;
  end if;
end;
$$;

create or replace function public.account_sync_event_cursor()
returns bigint
language sql
security definer
set search_path = public, pg_catalog
as $$
  select coalesce(max(event_id), 0)
  from public.account_sync_delta_events
  where user_id = auth.uid();
$$;

grant execute on function public.account_sync_event_cursor() to authenticated;

create or replace function public.push_account_sync_items(p_items jsonb)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_catalog
as $$
declare
  v_user_id uuid := auth.uid();
  v_now timestamptz := now();
  v_item jsonb;
  v_scope text;
  v_profile_id text;
  v_entity_key text;
  v_payload jsonb;
  v_deleted boolean;
  v_operation text;
  v_version bigint;
  v_count integer := 0;
begin
  if v_user_id is null then
    raise exception 'not_authenticated' using errcode = '28000';
  end if;

  if jsonb_typeof(p_items) <> 'array' then
    raise exception 'items_must_be_array' using errcode = '22023';
  end if;

  for v_item in select * from jsonb_array_elements(p_items) loop
    v_scope := nullif(trim(coalesce(v_item ->> 'scope', '')), '');
    v_profile_id := trim(coalesce(v_item ->> 'profile_id', v_item ->> 'profileId', ''));
    v_entity_key := nullif(trim(coalesce(v_item ->> 'entity_key', v_item ->> 'entityKey', '')), '');
    v_payload := coalesce(v_item -> 'payload', '{}'::jsonb);
    v_deleted := coalesce((v_item ->> 'deleted')::boolean, false);

    if v_scope is null or v_entity_key is null then
      raise exception 'missing_scope_or_entity_key' using errcode = '22023';
    end if;

    insert into public.account_sync_items (
      user_id,
      scope,
      profile_id,
      entity_key,
      payload,
      deleted_at,
      version,
      created_at,
      updated_at
    )
    values (
      v_user_id,
      v_scope,
      v_profile_id,
      v_entity_key,
      v_payload,
      case when v_deleted then v_now else null end,
      1,
      v_now,
      v_now
    )
    on conflict (user_id, scope, profile_id, entity_key) do update
      set payload = excluded.payload,
          deleted_at = excluded.deleted_at,
          version = public.account_sync_items.version + 1,
          updated_at = excluded.updated_at
    returning version into v_version;

    v_operation := case when v_deleted then 'delete' else 'upsert' end;

    insert into public.account_sync_delta_events (
      user_id,
      scope,
      profile_id,
      entity_key,
      operation,
      payload,
      item_version,
      created_at
    )
    values (
      v_user_id,
      v_scope,
      v_profile_id,
      v_entity_key,
      v_operation,
      case when v_deleted then null else v_payload end,
      v_version,
      v_now
    );

    v_count := v_count + 1;
  end loop;

  return jsonb_build_object(
    'updated_count', v_count,
    'cursor', public.account_sync_event_cursor()
  );
end;
$$;

grant execute on function public.push_account_sync_items(jsonb) to authenticated;

create or replace function public.pull_account_sync_delta(
  p_since_event_id bigint default 0,
  p_limit integer default 500
)
returns table (
  event_id bigint,
  scope text,
  profile_id text,
  entity_key text,
  operation text,
  payload jsonb,
  item_version bigint,
  created_at timestamptz
)
language sql
security definer
set search_path = public, pg_catalog
as $$
  select
    e.event_id,
    e.scope,
    e.profile_id,
    e.entity_key,
    e.operation,
    e.payload,
    e.item_version,
    e.created_at
  from public.account_sync_delta_events e
  where e.user_id = auth.uid()
    and e.event_id > coalesce(p_since_event_id, 0)
  order by e.event_id asc
  limit least(greatest(coalesce(p_limit, 500), 1), 1000);
$$;

grant execute on function public.pull_account_sync_delta(bigint, integer) to authenticated;

create or replace function public.pull_account_sync_items(
  p_scope text default null,
  p_profile_id text default null,
  p_limit integer default 1000
)
returns table (
  scope text,
  profile_id text,
  entity_key text,
  payload jsonb,
  deleted_at timestamptz,
  version bigint,
  updated_at timestamptz
)
language sql
security definer
set search_path = public, pg_catalog
as $$
  select
    i.scope,
    i.profile_id,
    i.entity_key,
    i.payload,
    i.deleted_at,
    i.version,
    i.updated_at
  from public.account_sync_items i
  where i.user_id = auth.uid()
    and (p_scope is null or i.scope = p_scope)
    and (p_profile_id is null or i.profile_id = p_profile_id)
  order by i.updated_at desc
  limit least(greatest(coalesce(p_limit, 1000), 1), 5000);
$$;

grant execute on function public.pull_account_sync_items(text, text, integer) to authenticated;

-- Replace the legacy full-snapshot writer with a guarded version. It still
-- writes account_sync_state/user_settings for old clients, but refuses to let
-- an obviously poorer snapshot overwrite a richer cloud backup.
create or replace function public.save_account_sync_payload(p_payload text)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_catalog
as $$
declare
  v_user_id uuid := auth.uid();
  v_now timestamptz := now();
  v_payload_json jsonb;
  v_existing_payload_json jsonb;
  v_existing_payload text;
  v_incoming_profile_count integer := 0;
  v_existing_profile_count integer := 0;
  v_incoming_rank integer := 0;
  v_existing_rank integer := 0;
  v_incoming_coverage integer := 0;
  v_existing_coverage integer := 0;
  v_keep_existing boolean := false;
begin
  if v_user_id is null then
    raise exception 'not_authenticated' using errcode = '28000';
  end if;

  if p_payload is null or length(trim(p_payload)) = 0 then
    raise exception 'empty_account_sync_payload' using errcode = '22023';
  end if;

  v_payload_json := p_payload::jsonb;
  v_incoming_profile_count := coalesce(public.account_sync_profile_count(v_payload_json), 0);
  v_incoming_rank := public.account_sync_restore_rank(v_payload_json);
  v_incoming_coverage := public.account_sync_scoped_coverage(v_payload_json);

  select payload
    into v_existing_payload
  from public.account_sync_state
  where user_id = v_user_id;

  if v_existing_payload is not null and length(trim(v_existing_payload)) > 0 then
    v_existing_payload_json := v_existing_payload::jsonb;
    v_existing_profile_count := coalesce(public.account_sync_profile_count(v_existing_payload_json), 0);
    v_existing_rank := public.account_sync_restore_rank(v_existing_payload_json);
    v_existing_coverage := public.account_sync_scoped_coverage(v_existing_payload_json);

    v_keep_existing :=
      v_incoming_rank < 40 and v_existing_rank >= 40;
  end if;

  if v_keep_existing then
    return jsonb_build_object(
      'accepted', false,
      'reason', 'existing_snapshot_is_richer',
      'user_id', v_user_id::text,
      'profile_count', v_existing_profile_count,
      'incoming_profile_count', v_incoming_profile_count,
      'rank', v_existing_rank,
      'incoming_rank', v_incoming_rank,
      'coverage', v_existing_coverage,
      'incoming_coverage', v_incoming_coverage
    );
  end if;

  insert into public.account_sync_state (user_id, payload, updated_at)
  values (v_user_id, p_payload, v_now)
  on conflict (user_id) do update
    set payload = excluded.payload,
        updated_at = excluded.updated_at;

  insert into public.user_settings (user_id, settings, created_at, updated_at)
  values (
    v_user_id,
    jsonb_build_object(
      'accountSyncPayload', p_payload,
      'accountSyncUpdatedAt', v_now::text
    ),
    v_now,
    v_now
  )
  on conflict (user_id) do update
    set settings = coalesce(public.user_settings.settings, '{}'::jsonb)
      || jsonb_build_object(
        'accountSyncPayload', p_payload,
        'accountSyncUpdatedAt', v_now::text
      ),
        updated_at = v_now;

  return jsonb_build_object(
    'accepted', true,
    'user_id', v_user_id::text,
    'updated_at', v_now::text,
    'profile_count', v_incoming_profile_count,
    'rank', v_incoming_rank,
    'coverage', v_incoming_coverage,
    'cursor', public.account_sync_event_cursor()
  );
end;
$$;

grant execute on function public.save_account_sync_payload(text) to authenticated;

-- Explicit grants for current Supabase projects with automatic grants disabled.
grant usage on schema public to authenticated;
revoke all on sequence public.account_sync_delta_events_event_id_seq from public, anon, authenticated;
-- RLS always enforces the currently authenticated auth.uid().
do $$
declare
  t text;
  owner_column text;
begin
  foreach t in array array[
    'profiles','watch_history','watched_movies','watched_episodes','watchlist',
    'episode_progress','sync_state','account_sync_state','user_settings',
    'profile_settings','profile_addons','profile_catalogs','profile_iptv_state',
    'profile_sync_events','account_sync_items','account_sync_delta_events'
  ] loop
    owner_column := case when t = 'profiles' then 'id' else 'user_id' end;
    execute format('alter table public.%I enable row level security', t);
    execute format('alter table public.%I force row level security', t);
    execute format('revoke all on table public.%I from public, anon, authenticated', t);
    execute format('grant select on table public.%I to authenticated', t);
    if t not in ('account_sync_items','account_sync_delta_events') then
      execute format('grant insert, update, delete on table public.%I to authenticated', t);
      execute format('drop policy if exists personal_own_rows on public.%I', t);
      execute format('create policy personal_own_rows on public.%I for all to authenticated using ((select auth.uid()) = %I) with check ((select auth.uid()) = %I)', t, owner_column, owner_column);
    end if;
  end loop;
end $$;

-- Existing delta/snapshot RPCs already scope all queries to auth.uid().
-- Remove default PUBLIC execute rights, allowing only signed-in clients.
revoke execute on function public.account_sync_event_cursor() from public, anon;
revoke execute on function public.push_account_sync_items(jsonb) from public, anon;
revoke execute on function public.pull_account_sync_delta(bigint,integer) from public, anon;
revoke execute on function public.pull_account_sync_items(text,text,integer) from public, anon;
revoke execute on function public.save_account_sync_payload(text) from public, anon;

-- RPC documented by the client. The caller cannot write another user's rows.
create or replace function public.mark_episode_watched(
  p_user_id uuid, p_tmdb_id integer, p_season integer, p_episode integer,
  p_show_trakt_id integer default null, p_source text default 'arvio'
)
returns void
language plpgsql
security invoker
set search_path = ''
as $$
begin
  if auth.uid() is null or p_user_id is distinct from auth.uid() then
    raise exception 'not_authenticated' using errcode = '28000';
  end if;
  insert into public.watched_episodes(user_id, profile_id, tmdb_id, season, episode, show_trakt_id, source)
  values (auth.uid(), 'default', p_tmdb_id, p_season, p_episode, p_show_trakt_id, p_source)
  on conflict (user_id,profile_id,tmdb_id,season,episode) do update
    set watched = true, watched_at = now(), updated_at = now(),
        show_trakt_id = coalesce(excluded.show_trakt_id, public.watched_episodes.show_trakt_id),
        source = excluded.source;
end;
$$;
revoke execute on function public.mark_episode_watched(uuid,integer,integer,integer,integer,text) from public, anon;
grant execute on function public.mark_episode_watched(uuid,integer,integer,integer,integer,text) to authenticated;

-- Keep update timestamps current for clients that omit them.
create or replace function public.personal_touch_updated_at()
returns trigger language plpgsql set search_path = '' as $$
begin
  if new.updated_at is not distinct from old.updated_at then
    new.updated_at := now();
  end if;
  return new;
end;
$$;
do $$
declare t text;
begin
  foreach t in array array['profiles','watch_history','watched_episodes','sync_state'] loop
    execute format('drop trigger if exists personal_touch on public.%I',t);
    execute format('create trigger personal_touch before update on public.%I for each row execute function public.personal_touch_updated_at()',t);
  end loop;
end $$;

-- Private avatar bucket; object path is <user UUID>/<profile ID>/<version>.jpg.
insert into storage.buckets(id, name, public, file_size_limit, allowed_mime_types)
values ('profile-avatars','profile-avatars',false,5242880,array['image/jpeg'])
on conflict (id) do update set public=false, file_size_limit=5242880,
  allowed_mime_types=array['image/jpeg'];

drop policy if exists personal_profile_avatars on storage.objects;
create policy personal_profile_avatars on storage.objects for all to authenticated
using (bucket_id = 'profile-avatars' and split_part(name, '/', 1) = (select auth.uid())::text)
with check (bucket_id = 'profile-avatars' and split_part(name, '/', 1) = (select auth.uid())::text);

commit;
notify pgrst, 'reload schema';
