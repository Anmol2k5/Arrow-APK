import json
import unittest
from unittest.mock import patch

from relay import CHAT_IDLE, OPENROUTER_URL, Config, Invalid, UpstreamFailure, make_chat_upstream, RelayServer
from test_chat import FakeChatOpener, FakeStream, MESSAGES
from test_providers import stream
from test_relay import CONF
from contextlib import contextmanager
from threading import Thread

MODEL = "test-owner/dummy-model"
KEY = "dummy-openrouter-local-test"
DONE = b"data: [DONE]\n\n"


def frame(**obj):
    return ("data: " + json.dumps(obj) + "\n\n").encode()


def chunk(delta=None, finish=None, **extra):
    return frame(choices=[{"delta": delta or {}, "finish_reason": finish, **extra}])


GOOD = (b": OPENROUTER PROCESSING\n\n" + chunk({"role": "assistant"})
        + chunk({"content": "Namaste", "reasoning": "hidden"})
        + chunk(finish="stop") + frame(choices=[], usage={"total_tokens": 10}) + DONE)


@contextmanager
def configured(payload):
    opener = FakeChatOpener(FakeStream(payload))
    config = Config(CONF.relay_token, CONF.openai_key, openrouter_key=KEY, openrouter_model=MODEL)
    with patch("relay.urllib.request.build_opener", return_value=opener):
        server = RelayServer(("127.0.0.1", 0), config, upstream=lambda *_: None,
                             chat_upstream=lambda *_: iter(["Other provider"]))
    thread = Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield server.server_port, opener
    finally:
        server.shutdown()
        server.server_close()
        thread.join()


class OpenRouterTests(unittest.TestCase):
    def test_selected_adapter_streams_only_text_via_fixed_endpoint(self):
        with configured(GOOD) as (port, opener):
            self.assertEqual(stream(port, {"messages": MESSAGES, "provider": "openrouter"}),
                             (200, [{"type": "delta", "text": "Namaste"}, {"type": "done"}]))
        self.assertEqual(len(opener.calls), 1)
        request, timeout = opener.calls[0]
        self.assertEqual((request.full_url, timeout), (OPENROUTER_URL, CHAT_IDLE))
        self.assertEqual(request.get_header("Authorization"), "Bearer " + KEY)
        payload = json.loads(request.data)
        self.assertEqual(payload["model"], MODEL)
        self.assertEqual(payload["messages"][1:], MESSAGES)
        self.assertEqual(payload["provider"], {"allow_fallbacks": False})
        self.assertNotIn("tools", payload)

    def test_refuses_errors_bad_finish_deltas_and_truncation(self):
        for payload in (
            chunk({"content": "hi"}) + DONE,
            chunk({"content": "hi"}) + chunk(finish="stop"),
            chunk({"content": "hi"}) + frame(error={"message": KEY}) + DONE,
            chunk({"content": "hi"}) + chunk(finish="length") + DONE,
            chunk({"tool_calls": []}) + chunk(finish="stop") + DONE,
            chunk({"content": "hi"}, error={"message": KEY}) + DONE,
            chunk({"content": "hi"}) + chunk(finish="stop") + chunk({"content": "extra"}) + DONE,
        ):
            opener = FakeChatOpener(FakeStream(payload))
            run = make_chat_upstream(KEY, opener, provider="openrouter", model=MODEL)
            with self.subTest(payload=payload), self.assertRaises(UpstreamFailure):
                list(run(MESSAGES, lambda: False))

    def test_rejects_partial_or_dynamic_or_url_shaped_model_configuration(self):
        for model in ("", "openrouter/auto", "https://example.com/path", "provider/../x", "x\n/y"):
            with self.subTest(model=model), self.assertRaises(Invalid):
                Config(CONF.relay_token, CONF.openai_key, openrouter_key=KEY, openrouter_model=model)
        self.assertNotIn(KEY, repr(Config(CONF.relay_token, CONF.openai_key,
                                          openrouter_key=KEY, openrouter_model=MODEL)))
