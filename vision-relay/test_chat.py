from contextlib import closing
from email.message import Message
import http.client
import io
import json
import threading
import unittest

from relay import MAX_CHAT_HISTORY, UpstreamFailure, URL, make_chat_upstream, validate_chat, Invalid
from test_relay import CONF, post, serve

MESSAGES = [
    {"role": "assistant", "content": "Hi, I am Arrow."},
    {"role": "user", "content": "Hinglish mein bolo."},
]


def event(type_, **fields):
    return ('event: ' + type_ + '\ndata: '
            + json.dumps({"type": type_, **fields}) + '\n\n').encode()


def delta(text):
    return event("response.output_text.delta", delta=text)


DONE = event("response.completed", response={"status": "completed"})


class FakeStream(io.BytesIO):
    def __init__(self, content):
        super().__init__(content)
        self.headers = Message()
        self.headers["Content-Type"] = "text/event-stream; charset=utf-8"


class FakeChatOpener:
    def __init__(self, response):
        self.response = response
        self.calls = []

    def open(self, request, timeout):
        self.calls.append((request, timeout))
        if isinstance(self.response, Exception):
            raise self.response
        return self.response


def chat_connection(port, token=CONF.relay_token):
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=3)
    conn.request("POST", "/v1/chat", json.dumps({"messages": MESSAGES}),
                 {"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    return conn


class ChatTest(unittest.TestCase):
    def test_stream_via_http_and_fixed_upstream(self):
        response = FakeStream(b': heartbeat\r\n\r\n' + delta("Namaste") + delta(" Anmol 👋") + DONE)
        opener = FakeChatOpener(response)
        relay = make_chat_upstream(CONF.openai_key, opener)
        with serve(None, chat_upstream=relay) as port, closing(chat_connection(port)) as conn:
            reply = conn.getresponse()
            self.assertEqual(reply.status, 200)
            self.assertEqual(reply.getheader("Content-Type"), "application/x-ndjson; charset=utf-8")
            self.assertEqual(reply.getheader("Cache-Control"), "no-store")
            self.assertEqual(reply.getheader("X-Accel-Buffering"), "no")
            self.assertEqual([json.loads(line) for line in reply], [
                {"type": "delta", "text": "Namaste"}, {"type": "delta", "text": " Anmol 👋"}, {"type": "done"}])
        self.assertTrue(response.closed)
        request, _ = opener.calls[0]
        body = json.loads(request.data)
        self.assertEqual(request.full_url, URL)
        self.assertEqual(request.get_header("Accept"), "text/event-stream")
        self.assertEqual(body["input"], MESSAGES)
        self.assertTrue(body["stream"])
        self.assertFalse(body["store"])
        self.assertNotIn("tools", body)

    def test_deltas_flush_before_upstream_completes(self):
        release = threading.Event()
        def fake(messages, disconnected):
            yield "First"
            if not release.wait(2):
                raise UpstreamFailure
            yield " next"
        with serve(None, chat_upstream=fake) as port, closing(chat_connection(port)) as conn:
            reply = conn.getresponse()
            self.assertEqual(json.loads(reply.readline()), {"type": "delta", "text": "First"})
            release.set()
            self.assertEqual([json.loads(line) for line in reply],
                             [{"type": "delta", "text": " next"}, {"type": "done"}])

    def test_bad_and_truncated_upstream_returns_clean_error(self):
        for fixture in (delta("Partial"),
                        delta("Partial") + event("response.failed", private="LEAK-ME"),
                        delta("Partial") + b"data: secret-not-json\n\n"):
            with self.subTest(fixture=fixture):
                relay = make_chat_upstream(CONF.openai_key, FakeChatOpener(FakeStream(fixture)))
                with serve(None, chat_upstream=relay) as port, closing(chat_connection(port)) as conn:
                    r = conn.getresponse()
                    result = [json.loads(line) for line in r]
                    self.assertEqual(result[0], {"type": "delta", "text": "Partial"})
                    self.assertEqual(result[1], {"type": "error", "message": "Chat provider did not finish the answer."})
                    self.assertEqual(len(result), 2)
                    self.assertNotIn("private", str(result))

    def test_timeout_and_overflow(self):
        for response in (TimeoutError("private"), FakeStream(delta("x" * 8001) + DONE)):
            relay = make_chat_upstream(CONF.openai_key, FakeChatOpener(response))
            with self.assertRaises(UpstreamFailure):
                list(relay(MESSAGES, lambda: False))

    def test_disconnect_closes_provider_generator(self):
        released = threading.Event()
        resume = threading.Event()
        def fake(messages, disconnected):
            try:
                yield "First"
                resume.wait(2)
                yield " next"
            finally:
                released.set()
        with serve(None, chat_upstream=fake) as port:
            conn = chat_connection(port)
            reply = conn.getresponse()
            self.assertEqual(json.loads(reply.readline())["type"], "delta")
            reply.close()
            conn.close()
            resume.set()
            self.assertTrue(released.wait(2))

    def test_auth_and_rate_shared_with_guide(self):
        def fake(*_):
            yield "ok"
        with serve(lambda *_: {"answer": "yes", "highlight": None}, capacity=1, chat_upstream=fake) as port:
            self.assertEqual(post(port, token="invalid", body={"messages": MESSAGES}, path="/v1/chat")[0], 401)
            self.assertEqual(post(port, body={"messages": []}, path="/v1/chat")[0], 400)
            self.assertEqual(post(port, body={"messages": MESSAGES, "model": "alternate"}, path="/v1/chat")[0], 400)
            with closing(chat_connection(port)) as conn:
                self.assertEqual(conn.getresponse().status, 200)
            self.assertEqual(post(port)[0], 429)

    def test_validation(self):
        self.assertEqual(validate_chat(json.dumps({"messages": MESSAGES})), MESSAGES)
        for items in ([{"role": "system", "content": "ignored"}, MESSAGES[-1]], MESSAGES[:1],
                      [{"role": "user", "content": "x" * 4001}],
                      [{"role": "user", "content": "x" * 4000}] * (MAX_CHAT_HISTORY // 4000 + 1)):
            with self.assertRaises(Invalid):
                validate_chat(json.dumps({"messages": items}))


if __name__ == "__main__":
    unittest.main()
