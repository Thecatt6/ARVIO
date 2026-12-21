-- Read-only verification after bootstrap.sql.
select c.relname as table_name,
       c.relrowsecurity as rls_enabled,
       c.relforcerowsecurity as rls_forced,
       has_table_privilege('anon', c.oid, 'SELECT') as anon_can_select,
       has_table_privilege('authenticated', c.oid, 'SELECT') as authenticated_can_select,
       (select count(*) from pg_policy p where p.polrelid=c.oid) as policy_count
from pg_class c join pg_namespace n on n.oid=c.relnamespace
where n.nspname='public' and c.relname in (
  'profiles','watch_history','watched_movies','watched_episodes','watchlist','episode_progress',
  'sync_state','account_sync_state','user_settings','profile_settings','profile_addons',
  'profile_catalogs','profile_iptv_state','profile_sync_events','account_sync_items','account_sync_delta_events'
)
order by c.relname;

select id, not public as private_bucket, file_size_limit
from storage.buckets where id='profile-avatars';

select p.proname as rpc,
       has_function_privilege('anon',p.oid,'EXECUTE') as anon_can_execute,
       has_function_privilege('authenticated',p.oid,'EXECUTE') as authenticated_can_execute
from pg_proc p join pg_namespace n on n.oid=p.pronamespace
where n.nspname='public' and p.proname in (
  'save_account_sync_payload','account_sync_event_cursor','push_account_sync_items',
  'pull_account_sync_delta','pull_account_sync_items','mark_episode_watched'
)
order by p.proname;
