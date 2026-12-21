# Optional Arrow account

Create a dedicated Supabase project, enable email auth and configure a
[passwordless OTP email template](https://supabase.com/docs/guides/auth/auth-email-passwordless)
using the OTP variable instead of a magic link. Configure project rate limits,
SMTP, and allow new users if signup is desired. Apply the profile migration
with your managed migration process; local data is not synced into this table.
Validate own-row access and denial for a second authenticated test user.

Build with EXPO_PUBLIC_ARROW_ACCOUNT_URL and
EXPO_PUBLIC_ARROW_ACCOUNT_PUBLISHABLE_KEY (project HTTPS origin and public
publishable key only). Never embed a Supabase secret or service-role key.
Account refresh tokens are stored through Expo SecureStore. Sign-out removes
the local token first and makes a best-effort request to revoke this session.
Guest mode sends no account request without a user-initiated email code or an
existing saved session.

## Google browser sign-in

Enable Google in the Supabase project and register that project's
Google callback (the HTTPS URL shown by Supabase) in the Google Cloud OAuth
configuration. Allow the exact app redirect arrow://account/callback in
Supabase. Build with EXPO_PUBLIC_ARROW_GOOGLE_SIGN_IN=1 to show the Google
button. Use a release distribution with a stable signer; validate that the
browser round trip returns to the same running installation. Arrow uses an
in-memory PKCE verifier and exchanges only the authorization code with the
configured project. A cold start or a canceled browser session requires a
fresh sign-in; no guessed session is restored.

ChatGPT plan sign-in is unrelated. OpenAI's [official OSS sign-in reference](https://developers.openai.com/siwc/token-sharing-open-source/sign-in)
documents system-browser HTTP loopback, not the Arrow Android scheme.
Android enrollment and plan inference remain unverified; no ChatGPT sign-in
button is exposed.

The default CI build has no configured backend and remains a guest build.
Live OTP/Google sign-in, backend deployment, profile UI, export and account
deletion are not verified or delivered by the default APK.
