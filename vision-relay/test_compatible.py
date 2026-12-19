import json
from contextlib import contextmanager
from threading import Thread
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import unittest
from unittest.mock import patch

from relay import Config, Invalid, RelayServer, valid_compatible_url, make_chat_upstream
from test_chat import FakeChatOpener, FakeStream, MESSAGES
from test_openrouter import GOOD
from test_providers import stream
from test_relay import CONF

LOOPBACK = "http://127.0.0.1:8081/v1/chat/completions"


@contextmanager
def configured(url, key=""):
    config = Config(CONF.relay_token, "", compatible_url=url, compatible_key=key, compatible_model="fixture")
    opener = FakeChatOpener(FakeStream(GOOD))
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


class CompatibleTests(unittest.TestCase):
    def test_local_backend_does_not_need_openai_or_a_provider_key(self):
        with configured(LOOPBACK) as (port, opener):
            self.assertEqual(stream(port, {"messages": MESSAGES})[0], 503)
            self.assertEqual(stream(port, {"provider": "compatible", "messages": MESSAGES}),
                             (200, [{"type": "delta", "text": "Namaste"}, {"type": "done"}]))
        self.assertEqual(len(opener.calls), 1)
        request = opener.calls[0][0]
        self.assertEqual(request.full_url, LOOPBACK)
        self.assertIsNone(request.get_header("Authorization"))
        self.assertEqual(json.loads(request.data)["model"], "fixture")
        self.assertNotIn("provider", json.loads(request.data))

    def test_real_loopback_uses_compatible_http_sse(self):
        requests = []

        class Inference(BaseHTTPRequestHandler):
            def do_POST(self):
                requests.append((self.path, json.loads(self.rfile.read(int(self.headers["Content-Length"])))))
                self.send_response(200)
                self.send_header("Content-Type", "text/event-stream")
                self.send_header("Content-Length", str(len(GOOD)))
                self.end_headers()
                self.wfile.write(GOOD)

            def log_message(self, *_):
                pass

        with ThreadingHTTPServer(("127.0.0.1", 0), Inference) as server:
            thread = Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                send = make_chat_upstream("", provider="compatible", model="owner/model:latest",
                                          compatible_url=f"http://127.0.0.1:{server.server_port}/v1/chat/completions")
                self.assertEqual(list(send(MESSAGES, lambda: False)), ["Namaste"])
            finally:
                server.shutdown()
                thread.join()
        self.assertEqual(len(requests), 1)
        self.assertEqual(requests[0][0], "/v1/chat/completions")
        self.assertEqual(requests[0][1]["model"], "owner/model:latest")

    def test_https_uses_only_server_owned_configuration(self):
        url = "https://example.test:8443/api/v1/chat/completions"
        with configured(url, "local-test-fixture") as (port, opener):
            self.assertEqual(stream(port, {"provider": "compatible", "messages": MESSAGES,
                                           "url": "https://bad.example"})[0], 400)
            self.assertEqual(stream(port, {"provider": "compatible", "messages": MESSAGES})[0], 200)
        self.assertEqual(len(opener.calls), 1)
        self.assertEqual(opener.calls[0][0].full_url, url)
        self.assertEqual(opener.calls[0][0].get_header("Authorization"), "Bearer local-test-fixture")

    def test_rejects_url_ambiguity_cleartext_lan_and_keyless_https(self):
        for url in ("http://localhost:8080/v1/chat/completions", "http://127.0.0.1/v1/chat/completions",
                    "http://192.168.0.2:9090/v1/chat/completions", "https://example.test/v1/chat/completions?",
                    "https://user@example.test/v1/chat/completions", "https://example.test:bad/v1/chat/completions",
                    "https://example.test/a/../v1/chat/completions", "https://example.test/v1/chat/completions#",
                    "https://example.test\\@other/v1/chat/completions", "https://example.test/%2e/v1/chat/completions"):
            self.assertFalse(valid_compatible_url(url), url)
        with self.assertRaises(Invalid):
            Config(CONF.relay_token, "", compatible_url="https://example.test/v1/chat/completions", compatible_model="fixture")
