# Arrow This Phone vision relay

This is a single-owner relay for the optional screenshot guide. It listens on
loopback and sends a question and the exact approved screenshot crop to the
[OpenAI Responses vision API](https://developers.openai.com/api/docs/guides/images-vision)
using `gpt-5-mini`. It returns advice and an optional highlight, not tool calls
or device actions. Nothing is deployed by this repository.

## Run it

Requires Python 3.11+; no pip packages. Set these environment variables using
your service manager or other local secret management, not in Git or a chat:

- `OPENAI_API_KEY`: server-only, restricted OpenAI project credential. This is
  separate from a ChatGPT subscription and incurs API charges.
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
only `POST /v1/guide`, forward the Authorization header, and enter the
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

## Privacy and tests

No screenshots, questions, replies or tokens are written to disk or logged by
this relay. The HTTPS host and OpenAI receive the question and previewed
crop. `store:false` asks the Responses API not to store application state; it
does not guarantee zero third-party retention. The provider's current
[data controls](https://developers.openai.com/api/docs/guides/your-data) still
apply. Do not upload banking, passwords, OTPs, private chats or other sensitive
content. The relay will not connect to another provider, follow redirects,
execute model suggestions, or require PC pairing.

Run `python3 -B -m unittest -v` from this directory. Tests exercise a real
loopback HTTP relay against a deterministic in-process simulated provider.
No live provider key, external provider traffic or Android device is needed.
