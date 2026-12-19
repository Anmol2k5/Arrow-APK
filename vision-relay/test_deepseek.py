from contextlib import contextmanager
import json
from threading import Thread
import unittest
from unittest.mock import patch

from relay import CHAT_IDLE, DEEPSEEK_URL, Config, Invalid, RelayServer, UpstreamFailure, make_chat_upstream
from test_chat import FakeChatOpener, FakeStream, MESSAGES
from test_openrouter import chunk, frame, DONE
from test_providers import stream
from test_relay import CONF

MODEL = "test-model-fixture"
KEY = "unit-test-deepseek-credential"
GOOD = (
    b": keepalive\n\n" + chunk({"role": "assistant", "content": ""})
    + chunk({"content": "Namaste", "reasoning_content": "not returned"})
    + frame(choices=[{"index": 0, "delta": {"content": ""}, "finish_reason": "stop"}],
            usage={"total_tokens": 14}) + DONE
)


@contextmanager
def configured(payload):
    opener = FakeChatOpener(FakeStream(payload))
    config = Config(CONF.relay_token, "", deepseek_key=KEY, deepseek_model=MODEL)
    with patch("relay.urllib.request.build_opener", return_value=opener):
        server = RelayServer(("127.0.0.1", 0), config)
    thread = Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield server.server_port, opener
    finally:
        server.shutdown()
        server.server_close()
        thread.join()


class DeepSeekTests(unittest.TestCase):
    def test_enabled_adapter_routes_only_explicit_selection_and_ignores_reasoning(self):
        with configured(GOOD) as (port, opener):
            self.assertEqual(stream(port, {"messages": MESSAGES})[0], 503)
            self.assertEqual(stream(port, {"messages": MESSAGES, "provider": "deepseek",
                                           "endpoint": "https://other.example"})[0], 400)
            self.assertEqual(stream(port, {"messages": MESSAGES, "provider": "deepseek"}),
                             (200, [{"type": "delta", "text": "Namaste"}, {"type": "done"}]))
        self.assertEqual(len(opener.calls), 1)
        request, timeout = opener.calls[0]
        self.assertEqual(request.full_url, DEEPSEEK_URL)
        self.assertEqual(request.get_header("Authorization"), "Bearer " + KEY)
        self.assertEqual(timeout, CHAT_IDLE)
        payload = json.loads(request.data)
        self.assertEqual(payload["model"], MODEL)
        self.assertEqual(payload["messages"][1:], MESSAGES)
        self.assertEqual(payload["thinking"], {"type": "disabled"})
        self.assertEqual(payload["max_tokens"], 1200)
        self.assertIs(payload["stream"], True)
        self.assertNotIn(KEY, request.data.decode())
        self.assertTrue({"tools", "provider", "api_key"}.isdisjoint(payload))

    def test_missing_adapter_configuration_fails_closed_and_key_is_not_repr(self):
        for kwargs in ({"deepseek_key": KEY}, {"deepseek_model": MODEL},
                       {"deepseek_model": "https://bad.example/model", "deepseek_key": KEY},
                       {"deepseek_model": MODEL, "deepseek_key": "invalid\nvalue"}):
            with self.subTest(kwargs=kwargs), self.assertRaises(Invalid):
                Config(CONF.relay_token, CONF.openai_key, **kwargs)
        self.assertNotIn(KEY, repr(Config(CONF.relay_token, "", deepseek_key=KEY, deepseek_model=MODEL)))

    def test_requires_verified_stop_and_never_uses_nontext_output(self):
        for invalid in (chunk({"content": "ok"}) + DONE,
                        chunk({"content": "ok"}) + chunk(finish="stop"),
                        chunk({"content": "ok"}) + chunk(finish="length") + DONE,
                        chunk({"reasoning_content": "not an answer"}) + chunk(finish="stop") + DONE,
                        chunk({"tool_calls": [{"id": 12}]}) + chunk(finish="stop") + DONE,
                        frame(choices=[None]) + DONE,
                        frame(error={"message": KEY}) + DONE):
            upstream = make_chat_upstream(KEY, FakeChatOpener(FakeStream(invalid)), provider="deepseek", model=MODEL)
            with self.subTest(invalid=invalid), self.assertRaises(UpstreamFailure):
                list(upstream(MESSAGES, lambda: False))
