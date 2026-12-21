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

Before enabling a sign-in control, verify supported Android redirects and
distribution eligibility with OpenAI. Use Arrow's own authorized registration,
validate callbacks and tokens, store session material in platform-protected
storage, and verify an eligible Responses request with a consenting test
account. Do not copy a third-party client registration or session material.
The [preview limits](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)
exclude audio and transcription, among other capabilities. Do not advertise
voice as included in plan access.

## Arrow accounts

Google/email sign-in, account recovery, remote storage, and account deletion
are not implemented by this change. They require separate backend setup and
release signing/redirect configuration. An Arrow login would not establish
ChatGPT plan access. Guest data should stay local unless the user opts in to
a clearly described sync or migration.
