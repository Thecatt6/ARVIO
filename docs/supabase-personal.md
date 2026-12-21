# Personal Supabase — client keys
In the root `secrets.properties` (gitignored), set:
```properties
SUPABASE_URL=https://YOUR_PROJECT_REF.supabase.co
SUPABASE_PUBLISHABLE_KEY=sb_publishable_YOUR_PUBLIC_KEY
```
Gradle properties or environment variables also work. Never use an `sb_secret_`
key, database password or legacy `service_role` key in an Android build.
The new key is used for the API key header; the signed-in user's access JWT
remains the Authorization bearer. The old anon JWT configuration still works
when no publishable key is supplied.
With a publishable key, the app selects personal/direct Supabase mode, disables
the original Netlify auth, sync, analytics and proxy integration, and presents
email/password login rather than original web-device pairing. Existing upstream
sessions are not reused; the session store is scoped to the project URL.
Email confirmation follows your Supabase Auth settings. If enabled, confirm
the address before signing in. Google and Discord sign-in, QR pairing and
upstream-only endpoints are not configured for a personal backend.
This change does **not** create the database schema, storage policies or RPC
functions required by cloud sync. Those need a separate migration before using
the full feature against an empty project.

## Initialize an empty personal Supabase project

1. Open the **SQL Editor** in your project's Supabase dashboard.
2. Run the entire `supabase/personal/bootstrap.sql` as one query. It is
   transactional and designed for a new project (PostgreSQL 15+).
   Do not separately execute the older incremental migrations; they assume
   tables that did not ship with the original repository.
3. Run `supabase/personal/verify.sql`. All 16 listed public tables should
   have RLS enabled and forced, no SELECT permission for `anon`, and at
   least one policy. The avatar bucket should be private. All six client RPCs
   should deny anonymous execution.
4. Build ARVIO with your local project URL and publishable key. Register in
   the app, confirm the email if required, and sign in on a second device using
   the same account. First test history, watched status, profiles/settings
   and a small set of non-sensitive addon configurations.

The bootstrap intentionally excludes upstream-only device pairing, telemetry
and Netlify endpoints. Account snapshots and delta sync reuse the existing
repository migrations, while the initial tables, grants and avatar policies
are created explicitly. Existing Supabase projects require a separate migration
review; do not use this script to convert an unrelated production database.
