"""A receiver of Postfly's deliveries, in Python 3.10 or later, with nothing but the standard
library::

    POSTFLY_SIGNING_SECRET=<the signing secret of the destination> python3 receiver.py

It checks that each request comes from Postfly (Postfly-Signature), and does the work of a
delivery once, however often Postfly sends it (Idempotency-Key). What it rests on:
https://postfly.org/docs/deliveries#checking-that-a-request-comes-from-postfly
https://postfly.org/docs/deliveries#handling-a-delivery-once
"""

import hashlib
import hmac
import os
import re
import sys
import time
from http.server import BaseHTTPRequestHandler, HTTPServer

# How old a signature may be, in seconds. A request that was recorded cannot be sent later.
MAX_AGE_SECONDS = 300

SECONDS = re.compile(r"[0-9]{1,15}")


def is_from_postfly(secret: str, header: str | None, body: bytes, now: float | None = None) -> bool:
    """Whether Postfly signed this body.

    The header is ``t=<seconds>,v1=<hex>``: ``v1`` is the HMAC-SHA256, in lower-case hex, of
    ``t`` as it stands in the header, a dot, and the bytes of the body as they arrived, with the
    signing secret of the destination as the key.
    """
    parts = dict(part.split("=", 1) for part in (header or "").split(",") if "=" in part)
    t, v1 = parts.get("t", ""), parts.get("v1", "")
    if not SECONDS.fullmatch(t):
        return False
    signed = t.encode() + b"." + body
    expected = hmac.new(secret.encode(), signed, hashlib.sha256).hexdigest()
    in_time = abs((time.time() if now is None else now) - int(t)) <= MAX_AGE_SECONDS
    # compare_digest takes as long whatever the values are.
    return hmac.compare_digest(expected.encode(), v1.encode()) and in_time


# The keys of the deliveries that were handled. They are in memory in this example. Keep them in
# your database, in the transaction that does the work: they then outlive a restart, and work
# that fails leaves no key behind, so that the next attempt does it.
handled: set[str] = set()


def work(key: str, body: bytes) -> None:
    """The work of a delivery. Read the body and act on the event here, after the check."""
    print(f"handled {key} ({len(body)} bytes)", flush=True)


class Receiver(BaseHTTPRequestHandler):
    secret = ""

    def handle_delivery(self) -> None:
        # The body as it arrived, before anything parses it: the signature is of these bytes.
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))

        if not is_from_postfly(self.secret, self.headers.get("Postfly-Signature"), body):
            return self.answer(401, "The signature does not match.")
        # A test request from the page of the destination carries no event.
        if self.headers.get("Postfly-Test") == "true":
            return self.answer(200, "The test request arrived.")
        key = self.headers.get("Idempotency-Key")
        if not key:
            return self.answer(400, "The request has no Idempotency-Key.")
        if key in handled:
            return self.answer(200, "This delivery was handled before.")

        try:
            work(key, body)
        except Exception:
            # An answer of 5xx, and Postfly tries the delivery again later.
            return self.answer(500, "The work failed.")
        handled.add(key)
        self.answer(200, "Handled.")

    # A delivery has the method of the webhook that the source took.
    do_POST = do_PUT = do_PATCH = do_DELETE = handle_delivery

    def answer(self, status: int, text: str) -> None:
        data = f"{text}\n".encode()
        self.send_response(status)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, format: str, *args: object) -> None:
        pass


if __name__ == "__main__":
    Receiver.secret = os.environ.get("POSTFLY_SIGNING_SECRET", "")
    if not Receiver.secret:
        sys.exit("Set POSTFLY_SIGNING_SECRET to the signing secret of the destination.")
    # One request at a time, so that two attempts of a delivery cannot both do its work.
    HTTPServer(("", int(os.environ.get("PORT", "3000"))), Receiver).serve_forever()
