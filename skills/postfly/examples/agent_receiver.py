"""A receiver that hands Postfly's deliveries to an AI agent, in Python 3.10 or later, with
nothing but the standard library::

    POSTFLY_SIGNING_SECRET=<the signing secret of the destination> \\
    POSTFLY_URL=<the public URL of Postfly> \\
    AGENT_COMMAND='claude -p "Triage the GitHub issue of this webhook."' \\
    python3 agent_receiver.py

It is for a destination that acknowledges later. It checks that each request comes from Postfly
(Postfly-Signature), takes the delivery at once with 202, and runs AGENT_COMMAND with the body on
its standard input. When the command is done, it acknowledges the delivery: succeeded, with the
last line that the command wrote, or failed, to be tried again. The agent works on a delivery
once, however often Postfly sends it (Postfly-Delivery-Id), and a replay, which is a delivery of
its own, runs it again. What it rests on:
https://postfly.org/docs/deliveries#acknowledging-later
https://postfly.org/docs/deliveries#checking-that-a-request-comes-from-postfly
"""

import hashlib
import hmac
import json
import os
import re
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

# How old a signature may be, in seconds. A request that was recorded cannot be sent later.
MAX_AGE_SECONDS = 300

# The longest message of an acknowledgement, in characters.
MESSAGE_MAX = 500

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


# The deliveries by their Postfly-Delivery-Id: "running" while the agent works on one, "done" when
# it did. They are in memory in this example. Keep them in your database, so that they outlive a
# restart.
lock = threading.Lock()
runs: dict[str, str] = {}

# Where and with what a delivery that runs is acknowledged: the address and the token of its
# latest attempt. A token is good for one attempt, and Postfly sends a delivery again when the
# time for its acknowledgement is up.
acks: dict[str, tuple[str, str]] = {}


def run_agent(command: str, key: str, body: bytes) -> None:
    """Runs the agent on the body of a delivery, and acknowledges the delivery when it is done."""
    # The body is the agent's input, and never a part of the command: it is what anyone sent.
    done = subprocess.run(command, shell=True, input=body, capture_output=True)
    succeeded = done.returncode == 0
    said = (done.stdout if succeeded else done.stderr or done.stdout).decode(errors="replace")
    lines = said.strip().splitlines()
    ack = {"status": "succeeded" if succeeded else "failed"}
    if lines:
        ack["message"] = lines[-1][:MESSAGE_MAX]
    if not succeeded:
        ack["retry"] = True
    with lock:
        # Work that failed leaves no run behind, so that the next attempt runs the agent again.
        if succeeded:
            runs[key] = "done"
        else:
            del runs[key]
        url, token = acks.pop(key)
    print(f"agent {ack['status']} for {key}", flush=True)
    acknowledge(key, url, token, ack)


def acknowledge(key: str, url: str, token: str, ack: dict) -> None:
    """Sends the acknowledgement, and again for a while when it does not get through."""
    data = json.dumps(ack).encode()
    for wait in (1, 2, 4, 8, 16, 0):
        request = urllib.request.Request(url, data=data, method="POST")
        request.add_header("Authorization", f"Bearer {token}")
        request.add_header("Content-Type", "application/json")
        try:
            with urllib.request.urlopen(request, timeout=10):
                print(f"acknowledged {key} as {ack['status']}", flush=True)
                return
        except urllib.error.HTTPError as refused:
            # Sent again, these would be refused again: the token is of an attempt before (401),
            # or the delivery no longer awaits this acknowledgement (409).
            if refused.code in (400, 401, 409):
                print(f"not acknowledged {key}: {refused.code}", flush=True)
                return
            later = refused.headers.get("Retry-After", "")
            if wait and later.isdigit():
                wait = max(wait, int(later))
        except OSError:
            pass
        time.sleep(wait)
    print(f"not acknowledged {key}", flush=True)


class Receiver(BaseHTTPRequestHandler):
    secret = ""
    postfly_url = ""
    # Not "command": that is the method of the request, which the server sets.
    agent_command = ""

    def handle_delivery(self) -> None:
        # The body as it arrived, before anything parses it: the signature is of these bytes.
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))

        if not is_from_postfly(self.secret, self.headers.get("Postfly-Signature"), body):
            return self.answer(401, "The signature does not match.")
        # A test request from the page of the destination carries no event.
        if self.headers.get("Postfly-Test") == "true":
            return self.answer(200, "The test request arrived.")
        # Not Idempotency-Key, which a replay has too: a replay is to run the agent again.
        key = self.headers.get("Postfly-Delivery-Id")
        if not key:
            return self.answer(400, "The request has no Postfly-Delivery-Id.")
        url = self.headers.get("Postfly-Ack-Url", "")
        token = self.headers.get("Postfly-Ack-Token", "")
        # The signature is of the body, and not of the headers: an acknowledgement, with its
        # token, goes to Postfly and nowhere else.
        if not url.startswith(f"{self.postfly_url}/ack/") or not token:
            return self.answer(400, "The request has no Postfly-Ack-Url of Postfly, or no token.")

        with lock:
            run = runs.get(key)
            if run == "done":
                return self.answer(200, "This delivery was handled before.")
            acks[key] = (url, token)
            if run is None:
                runs[key] = "running"
                threading.Thread(
                    target=run_agent, args=(self.agent_command, key, body), daemon=True
                ).start()
        self.answer(202, "Taken. The agent runs, and acknowledges it when it is done.")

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
    Receiver.postfly_url = os.environ.get("POSTFLY_URL", "").rstrip("/")
    Receiver.agent_command = os.environ.get("AGENT_COMMAND", "")
    if not (Receiver.secret and Receiver.postfly_url and Receiver.agent_command):
        sys.exit("Set POSTFLY_SIGNING_SECRET, POSTFLY_URL and AGENT_COMMAND.")
    ThreadingHTTPServer(("", int(os.environ.get("PORT", "3000"))), Receiver).serve_forever()
