# Model connections and accounts

Arrow currently has a guest experience. Local content is not uploaded on launch.
A saved relay or a model catalog is not proof that a provider can answer. The
existing checked text reply path is the verification entry point. Gemini Nano
depends on local device and model availability. Relay chat capabilities only
describe the implemented chat transport, not the separate voice or vision paths.

## ChatGPT plan access

[Sign in with ChatGPT for open-source clients](https://developers.openai.com/siwc/token-sharing-open-source)
documents a browser/loopback authorization flow using a stable host identifier,
PKCE, and a client ID bound to the registering user/workspace. This is not the
same as an OpenAI API key or an Arrow account. Documentation for open-source
local clients does not establish Arrow's support on Android, or access for a
particular user, workspace, region, or distribution channel.

The personal overlay exposes an experimental sign-in control in Settings.
Access and refresh tokens stay in memory. This panel sends single text
questions separately from the relay. On Android 13+, **Talk to ChatGPT** also offers
an opt-in foreground text conversation. Android handles dictation and readback
locally. After explicit start, each question and up to three recent exchanges
are sent as text to OpenAI. No audio, screen image or phone tool is attached.
The voice loop ends on Stop, silence, leaving the panel or session expiry.
Interrupting a reply excludes it from subsequent context. Stop cannot
withdraw text already sent. Before distribution, verify Android
redirects, registration eligibility and a Responses request with a consenting
test account. A listed model alone does not prove access.
The [preview limits](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)
exclude audio and transcription, among other capabilities. Do not advertise
voice as included in plan access.

## Arrow accounts

Arrow includes an optional Supabase account client: verified email codes and
Google browser sign-in with PKCE. The build must specify the project's origin
and publishable key, and its owner must configure email delivery, Google OAuth
and the Android callback. The access token stays in memory; the refresh token
is stored with Expo SecureStore and removed on local sign-out. These paths have
automated contract tests, not a live sign-in result for this release. An Arrow
login does not establish ChatGPT plan access and does not turn on cloud memory
or backup. No user account or provider credentials are included in releases.
