from contextlib import contextmanager, closing
import http.client
import json
import threading
import unittest
from unittest.mock import patch
import urllib.error

from relay import ANTHROPIC_URL, CHAT_IDLE, Config, GEMINI_URL, Invalid, RelayServer
from relay import UpstreamFailure, make_chat_upstream, validate_chat
from test_chat import DONE, FakeChatOpener, FakeStream, MESSAGES, delta, event
from test_relay import CONF, post, serve

ANTHROPIC_MODEL = "claude-demo-test"
GEMINI_MODEL = "gemini-demo-test"
ANTHROPIC = (
    event("content_block_delta", delta={"type": "thinking_delta", "thinking": "hidden"})
    + event("content_block_delta", delta={"type": "text_delta", "text": "Namaste"})
    + event("message_delta", delta={"stop_reason": "end_turn"})
    + event("message_stop")
)


def gemini(**payload):
    return ("data: " + json.dumps(payload) + "\n\n").encode()


GEMINI = (
    gemini(candidates=[{"content": {"parts": [{"thought": True, "text": "hidden"}, {"text": "Namaste", "thoughtSignature": "not-visible-and-not-reused"}]}}])
    + gemini(candidates=[{"finishReason": "STOP"}])
)


@contextmanager
def configured():
    cfg = Config(CONF.relay_token, CONF.openai_key, "anthropic-offline-key", ANTHROPIC_MODEL,
                 "gemini-offline-key", GEMINI_MODEL)
    a = FakeChatOpener(FakeStream(ANTHROPIC))
    g = FakeChatOpener(FakeStream(GEMINI))
    with patch("relay.urllib.request.build_opener", side_effect=[a, g]):
        server = RelayServer(("127.0.0.1", 0), cfg, upstream=lambda *_: None,
                             chat_upstream=lambda *_: iter(["OpenAI"]))
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield server.server_port, a, g
    finally:
        server.shutdown()
        server.server_close()
        thread.join(1)


def stream(port, body):
    with closing(http.client.HTTPConnection("127.0.0.1", port, timeout=3)) as conn:
        conn.request("POST", "/v1/chat", json.dumps(body),
                     {"Authorization": "Bearer " + CONF.relay_token, "Content-Type": "application/json"})
        response = conn.getresponse()
        return response.status, [json.loads(line) for line in response]


class ProviderTests(unittest.TestCase):
    def test_legacy_and_explicit_openai_never_call_other_provider(self):
        with configured() as (port, a, g):
            for body in ({"messages": MESSAGES}, {"messages": MESSAGES, "provider": "openai"}):
                self.assertEqual(stream(port, body), (200, [{"type": "delta", "text": "OpenAI"}, {"type": "done"}]))
        self.assertEqual(a.calls, [])
        self.assertEqual(g.calls, [])

    def test_anthropic_and_gemini_http_route_and_provider_wire(self):
        with configured() as (port, a, g):
            for provider in ("anthropic", "gemini"):
                self.assertEqual(stream(port, {"messages": MESSAGES, "provider": provider}),
                                 (200, [{"type": "delta", "text": "Namaste"}, {"type": "done"}]))
        for opener in (a, g):
            self.assertEqual(len(opener.calls), 1)
            request, timeout = opener.calls[0]
            self.assertEqual(request.get_method(), "POST")
            self.assertEqual(timeout, CHAT_IDLE)
            self.assertEqual(request.get_header("Accept"), "text/event-stream")
            self.assertIsNone(request.get_header("Authorization"))
            self.assertNotIn("tools", json.loads(request.data))
        claude = a.calls[0][0]
        self.assertEqual(claude.full_url, ANTHROPIC_URL)
        self.assertEqual(claude.get_header("X-api-key"), "anthropic-offline-key")
        self.assertEqual(claude.get_header("Anthropic-version"), "2023-06-01")
        self.assertEqual(json.loads(claude.data)["messages"], MESSAGES)
        self.assertEqual(json.loads(claude.data)["model"], ANTHROPIC_MODEL)
        google = g.calls[0][0]
        self.assertEqual(google.full_url, GEMINI_URL + GEMINI_MODEL + ":streamGenerateContent?alt=sse")
        self.assertEqual(google.get_header("X-goog-api-key"), "gemini-offline-key")
        self.assertEqual([m["role"] for m in json.loads(google.data)["contents"]], ["model", "user"])

    def test_unconfigured_returns_safe_503_without_fallback(self):
        def must_not_run(*_):
            self.fail("unconfigured provider must not invoke OpenAI")
        with serve(None, chat_upstream=must_not_run) as port:
            for provider in ("anthropic", "gemini"):
                status, body, cache = post(port, {"messages": MESSAGES, "provider": provider}, path="/v1/chat")
                self.assertEqual((status, cache), (503, "no-store"))
                self.assertEqual(body, {"error": "Selected chat provider is not configured on this relay."})

    def test_config_and_client_reject_arbitrary_destinations(self):
        for bad in ("unknown", [], {}, "https://example.com", "Gemini", None):
            with self.subTest(bad=bad), self.assertRaises(Invalid):
                validate_chat(json.dumps({"messages": MESSAGES, "provider": bad}))
        for fields in ({"gemini_key": "key"}, {"anthropic_model": "model"},
                       {"gemini_key": "key\r\nleak", "gemini_model": GEMINI_MODEL},
                       {"gemini_key": "key", "gemini_model": "../hazard?x=1"}):
            with self.subTest(fields=fields), self.assertRaises(Invalid):
                Config(CONF.relay_token, CONF.openai_key, **fields)

    def test_malformed_truncated_refused_and_non_text_fail(self):
        fixtures = (
            ("anthropic", event("content_block_delta", delta={"type": "text_delta", "text": "x"})),
            ("anthropic", event("message_delta", delta={"stop_reason": "refusal"}) + event("message_stop")),
            ("anthropic", event("content_block_delta", delta={"type": "input_json_delta", "partial_json": "{}"})),
            ("anthropic", event("content_block_start", content_block={"type": "tool_use"}) + event("message_stop")),
            ("gemini", gemini(candidates=[{"finishReason": "MAX_TOKENS", "content": {"parts": [{"text": "x"}]}}])),
            ("gemini", gemini(candidates=[{"finishReason": "STOP", "content": {"parts": [{"functionCall": {}}]}}])),
            ("gemini", gemini(promptFeedback={"blockReason": "SAFETY"})),
        )
        for provider, data in fixtures:
            with self.subTest(provider=provider, data=data), self.assertRaises(UpstreamFailure):
                list(make_chat_upstream("offline", FakeChatOpener(FakeStream(data)),
                                        provider=provider)(MESSAGES, lambda: False))

    def test_disconnected_or_refused_upstream_never_falls_back(self):
        blocked = FakeChatOpener(FakeStream(delta("x") + DONE))
        with self.assertRaises(UpstreamFailure):
            list(make_chat_upstream("offline", blocked, provider="gemini")(MESSAGES, lambda: True))
        self.assertEqual(blocked.calls, [])
        refused = FakeChatOpener(urllib.error.URLError("private upstream information"))
        with self.assertRaises(UpstreamFailure):
            list(make_chat_upstream("offline", refused, provider="anthropic")(MESSAGES, lambda: False))
        self.assertEqual(len(refused.calls), 1)


if __name__ == "__main__":
    unittest.main()
