# Arrow This Phone vision relay

This is a single-owner relay for standalone text chat and the optional screenshot guide. It listens on
loopback and sends a question and the exact approved screenshot crop to the
[OpenAI Responses vision API](https://developers.openai.com/api/docs/guides/images-vision)
using `gpt-5-mini`. It returns advice and an optional highlight, not tool calls
or device actions. Nothing is deployed by this repository.

## Run it

Requires Python 3.11+; no pip packages. Set these environment variables using
your service manager or other local secret management, not in Git or a chat:

- `OPENAI_API_KEY`: optional server-only, restricted OpenAI project credential.
  This is separate from a ChatGPT subscription and incurs API charges. Required
  for OpenAI chat or vision; configure at least one provider below for text.
- `ARROW_RELAY_TOKEN`: a separate owner-only random bearer token, 32–128 ASCII
  letters/digits/hyphens/underscores. For example, generate a 43-character
  value locally using `python3 -c 'import secrets; print(secrets.token_urlsafe(32))'`.
  Never substitute your OpenAI key here.
- `ARROW_RELAY_PORT`: optional local port, default `8787`.

```sh
cd vision-relay
python3 relay.py
```

The listener is deliberately fixed to `127.0.0.1`. Put it behind an HTTPS
reverse proxy you own, with a certificate trusted by the test device. Expose
only `POST /v1/guide` and `POST /v1/chat`, forward the Authorization header, and enter the
HTTPS endpoint and relay token in Arrow. Never expose the local HTTP port
or disable Android TLS certificate verification. Disable proxy access logs
or ensure they omit headers, bodies and identities; disable request-body
logging and tracing. Set a request body limit of 1,500,000 bytes, header and
body read timeouts, and appropriate proxy/network rate controls. Use a
restricted test API project and set a low billing alert or enforced quota
where supported. The relay itself limits concurrent sockets to four and
allows twelve validated requests per rolling minute, per process. These are
not a multi-user identity or billing system.

## Wire protocol

`POST /v1/guide` with `Authorization: Bearer <relay token>`,
`Content-Type: application/json`, and a fixed Content-Length:

```json
{"question":"Which switch should I tap?","image_data_url":"data:image/png;base64,..."}
```

It accepts a base64 PNG or JPEG, up to 1,000,000 decoded bytes and at most
1600×1600 pixels. It accepts at most 1,000 question characters. It does not
fetch image URLs. The previewed image must not contain secrets. Successful
responses have this shape (normalized to the crop, not the entire screen):

```json
{"answer":"Tap the toggle next to Battery Saver.","highlight":{"left":0.15,"top":0.28,"right":0.84,"bottom":0.38}}
```

The highlight may be `null` if there is no reliable target; model output is
textual advice with no guarantee of correctness. Non-success responses expose
only sanitized error strings; clients must treat them as errors.

## Standalone text chat

`POST /v1/chat` uses the same relay bearer as the guide. Send JSON with a
fixed Content-Length and only the fields shown below:

```json
{"messages":[{"role":"user","content":"Help me plan my study session."}]}
```

The relay accepts 1–24 text messages with roles `user` or `assistant`; the
final message must be `user`. Limit: 4,000 characters per message, 24,000
characters of combined history and 160,000 encoded request bytes. With no
provider (or explicit `"openai"`), the relay sends only that history to
the OpenAI Responses streaming endpoint with no tools and `store:false`.
Chat and screenshot analysis share the rate limit.

An app may explicitly add `"provider":"anthropic"`, `"provider":"gemini"`, `"provider":"openrouter"`, `"provider":"deepseek"`, or `"provider":"compatible"`
to the JSON object, after the user selects the destination. Enable these
independently with server-only environment pairs:

| Provider | API key | Model ID |
| --- | --- | --- |
| Anthropic | `ANTHROPIC_API_KEY` | `ARROW_ANTHROPIC_MODEL` |
| Gemini | `GEMINI_API_KEY` | `ARROW_GEMINI_MODEL` |
| OpenRouter | `OPENROUTER_API_KEY` | `ARROW_OPENROUTER_MODEL` |
| DeepSeek | `DEEPSEEK_API_KEY` | `ARROW_DEEPSEEK_MODEL` |

Use a supported model ID from the respective account; there is no default
model for an optional provider. Leave both variables absent to disable that
provider. An invalid or partial configuration fails at server startup;
requesting a disabled provider returns a sanitized HTTP 503 before opening
a stream. Only the official HTTPS [Anthropic Messages](https://platform.claude.com/docs/en/build-with-claude/streaming)
[Gemini API](https://ai.google.dev/api/generate-content), and [OpenRouter Chat Completions](https://learn.openrouter.ai/courses/first-request/make-a-request) endpoints are used. OpenRouter requires a fixed namespaced model, not an automatic router; fallback routing is disabled in the request. DeepSeek uses its [official Chat Completion endpoint](https://api-docs.deepseek.com/api/create-chat-completion/) with non-thinking streaming text and a server-configured model from the [DeepSeek API docs](https://api-docs.deepseek.com/). These connections require API credentials, not consumer account sessions.
There is no automatic fallback, tool invocation or client-side key. The separate
screenshot guide still uses only OpenAI and needs `OPENAI_API_KEY`; a text-only
installation returns a configuration error for vision rather than using another model.

For an owner-operated compatible service, set `ARROW_COMPATIBLE_CHAT_URL` (fixed
HTTPS URL ending in `/v1/chat/completions`), `ARROW_COMPATIBLE_MODEL` (fixed model
ID), and `ARROW_COMPATIBLE_API_KEY` on the relay. For an inference service hosted
on the **same** trusted relay computer, the explicit loopback form
`http://127.0.0.1:<port>/v1/chat/completions` accepts a server without an API key.
The Android app still requires HTTPS to the relay. No request can choose the
upstream or follow a redirect. Select only a trustworthy host: it receives your
text and configured auth value. This is not on-phone inference.

### Ollama or LM Studio on the relay computer

Start and keep one runtime bound to IPv4 loopback on the same machine as
the Python relay. Use the exact installed/loaded model identifier for
`ARROW_COMPATIBLE_MODEL`; no model is bundled, assumed, or auto-downloaded.
Choose **Compatible / local runtime** in Arrow’s relay settings.

| Runtime | `ARROW_COMPATIBLE_CHAT_URL` if using the documented default port |
| --- | --- |
| [Ollama OpenAI compatibility](https://docs.ollama.com/api/openai-compatibility) | `http://127.0.0.1:11434/v1/chat/completions` |
| [LM Studio OpenAI compatibility](https://lmstudio.ai/docs/developer/openai-compat) | `http://127.0.0.1:1234/v1/chat/completions` |

Change the port if configured differently. Leave `ARROW_COMPATIBLE_API_KEY`
unset only when the local runtime does not require authentication. If you want
local processing, choose a **local** downloaded model (not a runtime cloud-model
option). The phone still communicates over HTTPS with your relay; it is not
an offline on-phone LLM. Arrow accepts a valid SSE text stream with a clean
`stop` finish and `[DONE]`; unsupported modalities, interrupted streams,
credential errors, and configurations that cannot stream are surfaced without
fallback. Test with Arrow’s optional one-prompt connection check after setup.
The repository tests simulated compatible servers, not an installed local runtime.

The response starts with HTTP 200, `application/x-ndjson; charset=utf-8`,
and one JSON event per line, flushed as it arrives:

```jsonl
{"type":"delta","text":"Start with "}
{"type":"delta","text":"one 25-minute review block."}
{"type":"done"}
```

After streaming starts, failures finish with one
`{"type":"error","message":"Chat provider did not finish the answer."}`
event instead of `done`. A connection closed without a terminal event is
also incomplete. Auth, malformed requests and rate-limit failures use a
non-200 status with a sanitized JSON error (a saturated socket pool may
return an empty 503). Use response streaming with no buffering or caching at
the proxy. The relay sends `X-Accel-Buffering: no`, but proxy configuration
may still require disabling buffering explicitly. Allow a proxy read timeout
long enough for streamed responses. Provider socket idle timeout is 15
seconds; a 45-second deadline is checked between records. Client disconnects
close the upstream at the next detected socket drop, write failure or
upstream read timeout. A proxy can delay disconnect propagation.

## Privacy and tests

No screenshots, questions, chat histories, replies or tokens are written to disk or logged by
this relay. The HTTPS host and the explicitly selected chat provider receive the text-chat history; for screenshot guidance, the host and OpenAI receive the screenshot question and previewed crop. `store:false` asks the Responses API not to store application state; it
does not guarantee zero third-party retention. [OpenAI data controls](https://developers.openai.com/api/docs/guides/your-data) apply to OpenAI traffic. The optional providers’ own retention and account policies apply to their text requests. Do not upload banking, passwords, OTPs, private chats or other sensitive
content. The relay only connects to the selected provider. It does not follow redirects, execute suggestions, or require PC pairing.

Run `python3 -B -m unittest -v` from this directory. Tests exercise a real
loopback HTTP relay against deterministic simulated image and streaming providers.
No live provider key, external provider traffic or Android device is needed.
