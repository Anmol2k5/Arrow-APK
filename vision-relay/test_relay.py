import base64
from contextlib import contextmanager
import http.client
import io
import json
import struct
import threading
import unittest
import urllib.error
import zlib

from relay import Config, Invalid, RelayServer, UpstreamFailure, URL, make_upstream, provider_payload, validate_answer, validate_request


def png():
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 1, 1, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(b"\0\xff\x00\x00")) + chunk(b"IEND", b""))


IMAGE = "data:image/png;base64," + base64.b64encode(png()).decode()
BODY = {"question": "Yeh kya hai?", "image_data_url": IMAGE}
RESULT = {"answer": "Yeh red pixel hai.", "highlight": {"left": .1, "top": .2, "right": .4, "bottom": .8}}
CONF = Config("x" * 32, "offline-test-key")


def model_response(value):
    return json.dumps({"status": "completed", "output": [{
        "type": "message", "role": "assistant",
        "content": [{"type": "output_text", "text": json.dumps(value)}],
    }]}).encode()


class FakeOpener:
    def __init__(self, raw):
        self.raw = raw
        self.calls = []

    def open(self, req, timeout):
        self.calls.append((req, timeout))
        if isinstance(self.raw, Exception):
            raise self.raw
        return io.BytesIO(self.raw)


@contextmanager
def serve(upstream, capacity=12, chat_upstream=None):
    server = RelayServer(("127.0.0.1", 0), CONF, upstream, capacity, chat_upstream)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield server.server_port
    finally:
        server.shutdown()
        server.server_close()
        thread.join(1)


def post(port, body=BODY, token=CONF.relay_token, path="/v1/guide", content_type="application/json"):
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=3)
    try:
        conn.request("POST", path, json.dumps(body), {"Content-Type": content_type,
                                                      "Authorization": "Bearer " + token})
        response = conn.getresponse()
        return response.status, json.loads(response.read()), response.getheader("Cache-Control")
    finally:
        conn.close()


class RelayTest(unittest.TestCase):
    def test_mock_provider_wire(self):
        opener = FakeOpener(model_response(RESULT))
        self.assertEqual(make_upstream(CONF.openai_key, opener)(BODY["question"], IMAGE), RESULT)
        req, timeout = opener.calls[0]
        self.assertEqual(req.full_url, URL)
        self.assertEqual(req.get_header("Authorization"), "Bearer offline-test-key")
        self.assertEqual(timeout, 25)
        data = json.loads(req.data)
        self.assertEqual(data["input"][0]["content"][1]["image_url"], IMAGE)
        self.assertEqual(data["input"][0]["content"][0]["text"], BODY["question"])
        self.assertFalse(data["store"])
        self.assertNotIn("tools", data)
        self.assertEqual(data["text"]["format"]["name"], "arrow_guide")

    def test_http_through_mock(self):
        opener = FakeOpener(model_response(RESULT))
        with serve(make_upstream(CONF.openai_key, opener)) as port:
            self.assertEqual(post(port, token="wrong")[0], 401)
            self.assertEqual(post(port, path="/other")[0], 404)
            self.assertEqual(post(port, content_type="text/plain")[0], 415)
            self.assertEqual(post(port, body={**BODY, "path": "sensitive.jpg"})[0], 400)
            self.assertFalse(opener.calls)
            self.assertEqual(post(port), (200, RESULT, "no-store"))
            self.assertEqual(len(opener.calls), 1)

    def test_rate_limit(self):
        calls = []
        def upstream(q, data):
            calls.append(q)
            return RESULT
        with serve(upstream, capacity=1) as port:
            self.assertEqual(post(port)[0], 200)
            self.assertEqual(post(port)[0], 429)
            self.assertEqual(len(calls), 1)

    def test_upstream_failures_sanitize(self):
        for raw in (b"bad content", model_response({"secret": "not returned"}),
                    urllib.error.HTTPError(URL, 429, "private provider body", {}, None),
                    b"x" * 512_001):
            with self.subTest(kind=type(raw)):
                with self.assertRaises(UpstreamFailure):
                    make_upstream(CONF.openai_key, FakeOpener(raw))(BODY["question"], IMAGE)
        opener = FakeOpener(urllib.error.HTTPError(URL, 401, "private provider body", {}, None))
        with serve(make_upstream(CONF.openai_key, opener)) as port:
            status, out, _ = post(port)
            self.assertEqual(status, 502)
            self.assertEqual(out, {"error": "Vision provider did not return a guide."})

    def test_request_validation(self):
        self.assertEqual(validate_request(json.dumps(BODY)), (BODY["question"], IMAGE))
        for body in ({**BODY, "image_data_url": "https://example.org/external.png"},
                     {**BODY, "image_data_url": "data:image/png;base64,abc!!"},
                     {**BODY, "image_data_url": "data:image/png;base64," + base64.b64encode(b"no").decode()},
                     {**BODY, "question": "a" * 1001},
                     {**BODY, "question": "Surrogate \ud800"}):
            with self.assertRaises(Invalid):
                validate_request(json.dumps(body))
        with self.assertRaises(Invalid):
            validate_request('{"question":"a","question":"b","image_data_url":""}')

    def test_validation_coordinates_and_no_result(self):
        self.assertEqual(validate_answer({"answer": "I can’t see it.", "highlight": None})["highlight"], None)
        for rect in ({**RESULT["highlight"], "left": True}, {**RESULT["highlight"], "right": 1.1},
                     {**RESULT["highlight"], "right": .01}, {**RESULT["highlight"], "right": float("nan")}):
            with self.assertRaises(Invalid):
                validate_answer({"answer": "a", "highlight": rect})

    def test_config_and_request(self):
        with self.assertRaises(Invalid):
            Config("too-short", "key")
        with self.assertRaises(Invalid):
            Config("x" * 32, "bad\nkey")
        data = provider_payload("Read the screenshot", IMAGE)
        self.assertEqual(data["model"], "gpt-5-mini")
        self.assertNotIn("tools", data)


if __name__ == "__main__":
    unittest.main()
