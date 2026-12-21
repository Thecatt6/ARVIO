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
