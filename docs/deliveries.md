---
title: Deliveries
description: What a destination gets from Postfly, how it checks that a request comes from Postfly,
  and what Postfly makes of the answer.
---

# Deliveries

When an event matches a connection, Postfly sends it to the destination of that connection.
This page says when a delivery is sent, what the destination gets, how it can check that a
request comes from Postfly, and what Postfly makes of the answer. What happens after an
attempt that failed is in [Retries](retries.md).

## When a delivery is sent

A delivery waits in a queue in the database until it is due. A new delivery is due at once.
One that failed is due when the wait of its retry policy is over. Every instance of Postfly
has a worker that takes the deliveries that are due off the queue and sends them, many at the
same time.

- **The longest due first.** This is not the order in which the events came. Deliveries are
  under way at the same time, and one that fails is tried again later, so a destination can
  get a newer event before an older one.
- **Not more at once than the destination may have.** A destination has a limit on the
  requests that are under way to it at the same time, which is 5 unless you change it. What
  is over the limit waits in the queue. It does not hold up the deliveries to other
  destinations. Each instance of Postfly counts for itself: with two instances, a destination
  can get twice as many requests at once.
- **Not more in a minute than the destination may get.** A destination can have a limit on the
  deliveries that it gets in a minute: in no 60 seconds does it get more from an instance of
  Postfly. It has none unless you set one. What is over the limit waits in the queue, as it
  does for the limit on the requests at once. Each instance counts for itself here too: with
  three instances and a limit of 60, a destination can get up to 180 deliveries in a minute.
- **Waiting uses up no attempt.** A delivery that waits for one of these limits has not been
  tried. Its attempts and the wait of [its retry policy](retries.md) start when it is sent.
- **Nothing to a paused destination.** Its deliveries wait until it is resumed.
- **At least once.** A destination can get the same delivery more than once: when its answer
  does not come in time, or when [an attempt is cut off](#when-an-attempt-is-cut-off) before
  the answer is stored. The header `Idempotency-Key` is there for that, see
  [Handling a delivery once](#handling-a-delivery-once).

> [!NOTE]
> Coming in the next release: the limit on the deliveries in a minute.

How many deliveries an instance sends at once, and how often it looks at the queue, is in
[Configuration](configuration.md#the-delivery-worker).

## The request

Postfly sends the event as it received it:

- **The same method.** A webhook arrives as `POST`, `PUT` or `PATCH`.
- **The same body**, byte for byte. Postfly never parses a body and writes it out again.
- **To the URL of the destination**, exactly as it was entered. Nothing of the path or the
  query string that the source used is added to it.

Every attempt uses a connection of its own, over HTTP/1.1.

```http
POST /hooks/billing HTTP/1.1
Content-Type: application/json
User-Agent: GitHub-Hookshot/abc1234
X-GitHub-Event: push
Authorization: Bearer the-token-of-the-destination
Postfly-Event-Id: 019b1f6e-5a10-7c3e-9d42-6f0a8b1c2d3e
Postfly-Delivery-Id: 019b1f6e-5a2c-7b08-a1f5-3c9d7e6f5a4b
Postfly-Attempt: 1
Idempotency-Key: 019b1f6e-5a10-7c3e-9d42-6f0a8b1c2d3e:019b1f6d-02aa-7e61-8c0f-1a2b3c4d5e6f
Postfly-Signature: t=1700000000,v1=c66208fca7fcb1ff7c605499eaadd0f661865918ab0e7c40af8f9cc3b659e5d5
Connection: close
Host: billing.example.com
Content-Length: 16

{"type": "test"}
```

## The headers

The headers come from three places. Where two of them have a header of the same name, the
later one counts.

### 1. The headers of the event

Postfly passes on the headers that the source sent, in the same order and spelling, with these
exceptions:

| Not passed on | Why |
|---|---|
| `Connection`, `Keep-Alive`, `Proxy-Authenticate`, `Proxy-Authorization`, `Proxy-Connection`, `TE`, `Trailer`, `Transfer-Encoding`, `Upgrade` | They describe the connection from the source to Postfly. The same goes for every header that the source named in `Connection`. |
| `Host`, `Content-Length`, `Expect` | Postfly sets them for the request that it makes. |
| `Accept-Encoding` | Postfly reads the answer itself, and it reads it as it comes. |
| `Cookie` | Cookies are between the source and Postfly. |
| `Postfly-Event-Id`, `Postfly-Delivery-Id`, `Postfly-Attempt`, `Idempotency-Key`, `Postfly-Signature`, `Postfly-Ack-Url`, `Postfly-Ack-Token`, `Postfly-Test` | Postfly sets them itself, so that a destination can rely on them. |

`User-Agent` is passed on like any other header. For an event that came without one, Postfly
sends `User-Agent: Postfly`.

### 2. The headers of the destination

A destination can have headers of its own, for example a token that the receiving service asks
for. They are stored encrypted, and they are sent with every request to that destination.

A destination cannot set a header of the table above, except `Cookie`. A value must not
contain a line break or another control character. A value with characters that are not ASCII
is sent as UTF-8.

### 3. The headers of Postfly

| Header | Value |
|---|---|
| `Postfly-Event-Id` | The id of the event. It is the same at every destination that gets the event. |
| `Postfly-Delivery-Id` | The id of the delivery: this event, to this destination. It is the same for every attempt. |
| `Postfly-Attempt` | Which attempt this is: `1` for the first one. |
| `Idempotency-Key` | The id of the event, a colon, and the id of the connection. It is the same for every attempt. |
| `Postfly-Signature` | The signature of the request. Only for a destination that has a signing secret. |
| `Postfly-Ack-Url` | Where to send the acknowledgement of the delivery. Only for a destination that [acknowledges later](#acknowledging-later). |
| `Postfly-Ack-Token` | The token that the acknowledgement brings back. It is new for every attempt. Only for a destination that acknowledges later. |
| `Postfly-Test` | `true`. Only on [a test request](#a-test-request), which carries no event. |

Postfly tries a delivery again when it gets no answer in time, and the destination may have
done its work by then: see [Handling a delivery once](#handling-a-delivery-once).

## Handling a delivery once

Postfly delivers at least once. A destination can get a delivery again: when its answer did not
come in time, when [an attempt was cut off](#when-an-attempt-is-cut-off), and after a backup of
the database was restored. Much of what a destination does with an event can happen twice
without harm. For the rest, there is `Idempotency-Key`:

- **It names the event and the connection:** the id of the event, a colon, and the id of the
  connection. Every attempt of a delivery has the same key, and so has a retry or a replay of it
  ([What the destination gets](#what-the-destination-gets)).
- **An event has a key for each connection.** An event that goes to two destinations, or through
  two connections to one destination, has a key for each.

A destination that must not do the same work twice keeps the keys of what it handled, in the
transaction that does the work. With PostgreSQL, a table:

```sql
CREATE TABLE handled_webhooks (
  idempotency_key text PRIMARY KEY,
  handled_at timestamptz NOT NULL DEFAULT now()
);
```

The transaction that handles a delivery starts with the key:

```sql
INSERT INTO handled_webhooks (idempotency_key) VALUES ($1) ON CONFLICT DO NOTHING;
```

- **The insert added a row:** the delivery is new. Do the work, commit, and answer `200`.
- **The insert added no row:** the delivery was handled before. Answer `200` and do nothing
  else.
- **The work failed:** the transaction is rolled back, the key with it, and the next attempt
  does the work.

The same delivery at the same moment waits at the insert until the first one has committed or
rolled back, and then finds the key or adds it. Keep a key at least as long as Postfly keeps the
event ([Old events](configuration.md#old-events)): its event can be replayed as long as it is
there.

Deliveries do not come in the order in which their events came
([When a delivery is sent](#when-a-delivery-is-sent)). A destination that needs an order goes by
what the event says, such as a time or a version that the provider put in it.

## Checking that a request comes from Postfly

Give the destination a signing secret, and Postfly signs every request to it:

```text
Postfly-Signature: t=1700000000,v1=c66208fca7fcb1ff7c605499eaadd0f661865918ab0e7c40af8f9cc3b659e5d5
```

- `t` is the time of the attempt, in seconds since 1970.
- `v1` is an HMAC-SHA256 in lower-case hex. Its key is the signing secret. What is signed is
  the value of `t` as it stands in the header, a dot, and the bytes of the body.

The line above is the signature of the body `{"type": "test"}` with the secret `s3cret`. This
gives the same value:

```sh
printf '1700000000.{"type": "test"}' | openssl dgst -sha256 -hmac 's3cret'
```

To check a request:

1. Take `t` and `v1` from the header.
2. Compute the HMAC over `t`, a dot and the body **as it arrived**, before anything parses it.
3. Compare the result with `v1`, with a comparison that takes the same time whatever the
   values are.
4. Refuse a request whose `t` is more than a few minutes old. Somebody who has recorded a
   request can then not send it again later.

Every attempt is signed when it is sent, so a retry has a time of its own.

In Python:

```python
import hashlib
import hmac
import time


def is_from_postfly(secret: str, header: str, body: bytes, max_age_seconds: int = 300) -> bool:
    parts = dict(part.split("=", 1) for part in header.split(",") if "=" in part)
    t, v1 = parts.get("t", ""), parts.get("v1", "")
    if not t.isdigit():
        return False
    signed = t.encode() + b"." + body
    expected = hmac.new(secret.encode(), signed, hashlib.sha256).hexdigest()
    in_time = abs(time.time() - int(t)) <= max_age_seconds
    return hmac.compare_digest(expected.encode(), v1.encode()) and in_time
```

## The answer

The status of the answer decides what happens to the delivery: a `2xx` status means that it is
delivered. [Retries](retries.md) has the other cases.

- **Postfly does not follow redirects.** A `3xx` status is an answer like any other, and the
  delivery fails with it. Enter the URL that the redirect points to.
- **The answer counts as soon as its status and headers are there.** Postfly keeps the status,
  the headers and the first 2 KB of the body, so that you can see them with the delivery. It
  does not read the rest of a longer body.
- The body is read as UTF-8, unless the `Content-Type` of the answer names another charset.
- An answer with more than 200 headers, or with a header line of more than 16 KB, is not
  accepted. The attempt counts as failed.

## The timeout

A destination has a timeout, which is 10 seconds unless you change it. It is the time for the
whole attempt: looking up the host name, connecting, sending the request, and waiting until
the status and the headers of the answer are there.

When the time is up before that, the attempt has failed, and the delivery is tried again later.
The destination may still have received the request. So a destination should answer quickly,
and do work that takes long after it has answered.

A destination that answers only when its work is done, such as an AI agent that takes a few
minutes, can be given a long timeout instead: up to 10 minutes, or what
[`POSTFLY_DELIVERY_MAX_TIMEOUT_MS`](configuration.md#the-delivery-worker) allows. The worker
holds such a delivery for as long, so it is not sent twice while the destination works on it.

> [!NOTE]
> Coming in the next release: timeouts of more than 60 seconds.

## Acknowledging later

> [!NOTE]
> Coming in the next release: destinations that acknowledge later.

A destination whose work takes longer than a request should, such as an AI agent, can take a
delivery at once and say later how the work went. Its settings say so: *Acknowledges later*
in the web UI, `asyncAck` in [the API](api.md#the-fields-of-a-destination).

- **Every request to it has two more headers.** `Postfly-Ack-Url` is where the
  acknowledgement goes: [the public URL](configuration.md#the-public-url) of Postfly, `/ack/`
  and the id of the delivery, so the public URL has to be an address at which the destination
  reaches Postfly. `Postfly-Ack-Token` is the token that the acknowledgement brings back. It is
  new for every attempt, and Postfly keeps only its SHA-256.
- **An answer with `202 Accepted` takes the delivery.** It then awaits the acknowledgement:
  *Awaiting ack* in the web UI, `AWAITING_ACK` in the API. The destination has 30 minutes for
  it, unless its settings give it another time (`ackTimeoutSeconds`), from 10 seconds to a day.
  Any other `2xx` answer says that the work is done, as at any destination, and what
  [Retries](retries.md) says about the other answers holds here too.
- **When the time is up, the attempt has failed,** as one that timed out: the delivery is tried
  again on the schedule of its connection, unless that was its last attempt, and says what went
  wrong: The destination did not acknowledge the delivery in time. Postfly finds it within 30
  seconds, and an acknowledgement that comes later is refused, also before then.
- **A delivery that awaits an acknowledgement holds no place** among the requests at once to
  its destination. To keep an expensive consumer from getting too much at a time, give the
  destination a limit a minute, or let it answer `429` or `503` while it is busy.
- **A test request has neither header.** It carries no delivery to acknowledge.

### Sending the acknowledgement

The acknowledgement is a `POST` to the address of `Postfly-Ack-Url`, with the token of
`Postfly-Ack-Token` in the header `Authorization`, and a JSON body:

```sh
curl -X POST "$ACK_URL" \
  -H "Authorization: Bearer $ACK_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"status": "failed", "message": "The model did not answer.", "retry": true}'
```

| Field | What it is |
|---|---|
| `status` | `succeeded` or `failed`: how the work went. |
| `message` | What the destination has to say about it, up to 500 characters. It can be left out. |
| `retry` | With `failed`, `true` asks for another attempt. It is `false` when it is left out. |

- **`succeeded` delivers the delivery.** `failed` fails it, and with `"retry": true` it is tried
  again on the schedule of its connection, see [Retries](retries.md), unless that was its last
  attempt. It says what went wrong: The destination acknowledged the delivery as failed.
- **The answer is `200`, with the delivery as it is now:** `{"id": "...", "state": "SUCCEEDED"}`.
- **The acknowledgement is noted on the attempt** that took the delivery, with its message,
  which the web UI shows as text. It is not in the audit log.
- **The same acknowledgement can be sent again,** with the same status and message, when its
  answer got lost. It is answered as the first one was and changes nothing.
- **A token is good for one attempt.** The next attempt has a new one, and the token of the
  attempt before acknowledges nothing.
- **An acknowledgement that comes before Postfly has the answer `202`** waits for it, up to 10
  seconds.

Postfly answers what it cannot take with an error in the form of [the API](api.md#errors):

| Status | `code` | What happened |
|---|---|---|
| `400` | `invalid_input` | A field cannot be used. `details.field` names it. |
| `400` | `invalid_body` | The body is not a JSON object. |
| `401` | `unauthenticated` | The token is not the one of the latest attempt of this delivery. Postfly does not say whether the delivery is there. |
| `409` | `not_awaiting_ack` | The delivery awaits no acknowledgement, or its time for one is up, and this one is not the one that it got. `details.state` is its state. |
| `413` | `body_too_large` | The body is larger than 1 MiB. |
| `415` | `unsupported_media_type` | The body is not sent as JSON (`Content-Type`). |
| `429` | `rate_limited` | More than 600 acknowledgements came from the address in a minute. `Retry-After` says in how many seconds to send it again. |

Behind a reverse proxy, the address is the one that the proxy names, see
[Behind a reverse proxy](configuration.md#behind-a-reverse-proxy).

## When an attempt is cut off

An attempt is cut off when Postfly cannot store what it came to: Postfly is stopped or crashes
while the request is under way, or it loses its database. Postfly cannot know then whether the
destination got the request, so it makes the attempt again.

- **A worker holds a delivery for a limited time.** That is the timeout of the destination
  plus 30 seconds: 40 seconds from the start of the attempt, with a timeout of 10 seconds.
- **A delivery that is held for longer goes back in the queue.** Every worker looks for such
  deliveries when it starts and every 30 seconds after that, whichever instance of Postfly
  held them. The delivery is due at once then.

So with a timeout of 10 seconds, an attempt that was cut off is made again 40 to 70 seconds
after it began. If no instance of Postfly is running then, it is made again when one starts.

Until the next attempt has ended, the delivery shows this as what went wrong:

> The attempt was cut off: Postfly stopped or failed before it could store a result. The
> destination may have received the request.

The attempt that was cut off keeps its number, so the next request has the next number in
`Postfly-Attempt`. Its `Idempotency-Key` is the same.

## HTTPS

For a URL that starts with `https://`, Postfly checks the certificate of the destination. The
certificate must be valid, it must be for the host name in the URL, and it must come from a
certificate authority that Java trusts. No setting turns this check off.

For a destination with a certificate from an authority of your own, start Postfly with a trust
store that has this authority in it. These are Java's own settings, and Postfly's container
takes them from the environment variable `JAVA_TOOL_OPTIONS`:

```sh
JAVA_TOOL_OPTIONS=-Djavax.net.ssl.trustStore=/certs/ca.p12 -Djavax.net.ssl.trustStorePassword=secret
```

The trust store takes the place of Java's list of authorities. If Postfly also sends to
destinations on the public internet, their authorities must be in it too.

## Where Postfly sends

Before every attempt, Postfly looks up the addresses of the destination's host and checks them
against the rules in [Where Postfly may send](configuration.md#where-postfly-may-send). The
request then goes to an address that was checked.

## When an attempt cannot be made

The delivery shows why an attempt failed. Some failures have nothing to do with the
destination's answer:

| What is wrong | What happens to the delivery |
|---|---|
| Postfly may not send to the address of the destination. | It fails. |
| The URL of the destination is not a URL that starts with `http://` or `https://`, or it has a user name or a password in it. | It fails. |
| A header of the destination cannot be sent. | It fails. |
| The host name of the destination has no address right now. | It is tried again. |
| The headers or the signing secret of the destination cannot be decrypted, because they were stored with another [encryption key](configuration.md#encryption-key) than the one that Postfly has. | It is tried again. |

## What waits and what failed

`GET /api/stats` says in numbers how the deliveries are doing right now. The dashboard of the
web UI shows them, and a program can watch them with an API key.

```json
{
  "queue": {"pending": 12, "inFlight": 3, "awaitingAck": 4, "retrying": 2},
  "failed": {
    "total": 7,
    "byDestination": [
      {
        "destinationId": "019b1f6c-9d3e-7a10-b2c4-5d6e7f8091a2",
        "count": 7,
        "firstFailedAt": "2026-03-01T09:14:07.120Z",
        "lastFailedAt": "2026-03-01T11:52:40.003Z"
      }
    ]
  }
}
```

- **`queue` counts the deliveries that are not at an end yet.** A `pending` one waits for its
  first attempt, an `inFlight` one is being sent, an `awaitingAck` one was taken by its
  destination, which [acknowledges it later](#acknowledging-later), and a `retrying` one waits
  for another attempt after one that failed.
- **`failed` counts the deliveries that failed and were not sent again.** A failed delivery
  counts until a retry or a replay repeats it, or until its event is deleted as an
  [old one](configuration.md#old-events). If the repeat fails too, it is the one that counts.
  So `count` is how many deliveries a
  [bulk retry](#retrying-everything-that-failed-at-a-destination) of the destination retries.
- **`byDestination` has the destinations where something failed,** the one with the most
  first. `firstFailedAt` and `lastFailedAt` say when the first and the last of these
  deliveries failed.
- **The numbers are counted when you ask.** Postfly keeps no totals, so there is no number of
  all deliveries that ever succeeded. What became of one event shows at the event. The
  [metrics](configuration.md#metrics) count, for each instance, what it did since it started.

## Why a delivery fails

> [!NOTE]
> Coming in the next release: the diagnosis of a delivery that fails.

When the latest attempt of a delivery failed, Postfly says why: at the delivery, on the page of
its event, and through the API (`GET /api/deliveries/{id}/diagnosis`). The diagnosis comes from
the attempts of the delivery and from the other deliveries to its destination. It is there
with the [AI features](ai.md) off, and no model writes any of it: the same attempts give the
same diagnosis.

```json
{
  "deliveryId": "019b1f6d-2a4c-7e10-8b3f-9c0d1e2f3a4b",
  "destinationId": "019b1f6c-9d3e-7a10-b2c4-5d6e7f8091a2",
  "attemptCount": 3,
  "category": "auth_rejected",
  "summary": "billing-api refused the delivery with 401 in all 3 attempts.",
  "scope": "destination",
  "since": "2026-03-01T14:02:11.408Z",
  "lastSucceededAt": "2026-03-01T14:01:58.120Z",
  "evidence": [
    "No delivery to billing-api succeeded since this one first failed.",
    "36 other deliveries to billing-api failed since the last success before this one, all of them the same way.",
    "billing-api sends headers of its own: Authorization.",
    "billing-api signs its deliveries with its signing secret."
  ],
  "suggestions": [
    "Check the headers of the destination, such as Authorization: a token can be wrong or expired.",
    "If the destination checks the signature of Postfly, check that it has the signing secret of the destination.",
    "Check whether the way the destination lets callers in changed, such as in a recent deploy."
  ]
}
```

`category` says why the latest attempt failed: by the status of the answer, by what went wrong
when there was none, or by what came of the [acknowledgement](#acknowledging-later). Each
category has its suggestions, which are the same for every delivery of the category:

| Category | The latest attempt | What to look at |
|---|---|---|
| `dns_failure` | The host name of the destination has no address. | Check the host name in the URL of the destination for a typo. Check that the machine of Postfly can look the host name up. A name of a private network needs the DNS server of that network. |
| `connection_refused` | Nothing took the connection at the host and the port of the URL. | Check that the service of the destination runs and listens on the port of its URL. Check the host and the port in the URL of the destination. If the destination runs in a container, check that the container of Postfly reaches it by that host name. |
| `tls_error` | The secure connection could not be set up, such as for a certificate that Java does not trust. | Check that the destination speaks HTTPS on the port of its URL. A service that speaks plain HTTP takes a URL with http://. Check that the certificate of the destination has not expired, and that it is for the host name of the URL. A certificate of an authority of your own has to be one that the Java of Postfly trusts. |
| `timeout` | No answer came within [the timeout](#the-timeout) of the destination, or it answered `408`. | Raise the timeout of the destination if its work takes longer. Let the destination answer at once and do its work afterwards, or have it acknowledge the delivery later. Check whether the destination is overloaded, or waits for something that does not answer. |
| `ssrf_blocked` | Postfly may not send to the address of the destination, see [Where Postfly sends](#where-postfly-sends). | Read what went wrong in the last attempt: it says which rule the address breaks. To send to an address of a private network, set `POSTFLY_DESTINATIONS_ALLOW_PRIVATE` to true. If `POSTFLY_DESTINATIONS_ALLOWLIST` is set, add the host of the destination to it. |
| `auth_rejected` | `401` or `403`. | Check the headers of the destination, such as `Authorization`: a token can be wrong or expired. If the destination checks the signature of Postfly, check that it has the signing secret of the destination. Check whether the way the destination lets callers in changed, such as in a recent deploy. |
| `not_found` | `404`. | Check the path in the URL of the destination. Check that the service of the destination still has this path, also after a recent deploy. |
| `payload_rejected` | `400`, `413` or `422`. | Read the answer of the destination: it often says what it did not take. Check whether the destination expects this kind of event. Filter rules keep out of the connection what it does not take. A 413 means that the body is larger than the destination takes: raise its limit. |
| `rate_limited` | `429`. | Set a limit on the deliveries in a minute for the destination, below what it takes. Lower the limit on the requests at once of the destination. |
| `server_error` | A `5xx` status. | Read the answer of the destination and its own log: the error is on its side. Check whether the destination is down, or was deployed just now. When it works again, retry the failed deliveries. |
| `ack_failed` | The destination took the delivery, and acknowledged it later as failed. | Read the message of the acknowledgement: the destination says there why its work failed. Fix the work of the destination, and retry the delivery. |
| `ack_timeout` | The destination took the delivery, and did not acknowledge it in time. | Check that the destination sends its acknowledgement to the `Postfly-Ack-Url` that it gets, with the `Postfly-Ack-Token`. Check that the destination can reach the public URL of Postfly (`POSTFLY_PUBLIC_URL`). Raise the time that the destination has for an acknowledgement if its work takes longer. |
| `unknown` | Anything else, such as a redirect, another `4xx` status, or a URL that cannot be used. | Read what went wrong in the last attempt, or the answer of the destination. Send a test request from the page of the destination, and compare. |

- **`scope` says what the failure is about.** `event` is this delivery, such as its payload:
  the destination takes other deliveries. `destination` is everything to the destination.
  Postfly goes by the other deliveries to the destination. If one of them succeeded between
  the first attempt of this delivery that failed and its latest, it is `event`. Otherwise, if
  others failed since the last success before this one, it is `destination`. Otherwise nothing
  else tells, and the category does: `payload_rejected` and `ack_failed` are `event`, because
  the destination took the request, and every other category is `destination`.
- **`since` is when the failure began:** the first attempt of this delivery that failed, or for
  `destination` the first attempt to the destination that failed after its last success, if
  that came before.
- **`lastSucceededAt` is when the latest delivery to the destination succeeded,** or `null` if
  Postfly keeps none: a delivery goes with its event, when that is deleted as an
  [old one](configuration.md#old-events).
- **`evidence` says in sentences what the diagnosis goes by:** the other deliveries to the
  destination, and what the destination has that fits the category, such as the names of its
  headers for `auth_rejected`, its timeout for `timeout`, or the wait that it asked for with
  `Retry-After` for `rate_limited`.
- **Nothing of it comes from the destination.** The summary and the evidence have no word of
  its answers and no value of their headers: those are at the attempts.
- **A delivery without an attempt, or whose latest attempt did not fail, has no diagnosis.**
  The API answers it with `409` and `delivery_not_failed`.
- **It is worked out when you ask.** The other deliveries that fail are read each time, so it
  takes longer the more deliveries to the destination fail.
- **A model can explain it too.** With the AI features on, **Explain this failure** below the
  diagnosis asks a model why the delivery fails, and shows its answer as the **AI explanation**,
  with what went to the model: see
  [An explanation of a failure](ai.md#an-explanation-of-a-failure). The diagnosis stays as it is.

### The failed deliveries by why they failed

The page of the failed deliveries has, for each destination, the failed deliveries grouped by
their category and their scope. The API has them at `GET /api/deliveries/failed`:

```json
{
  "total": 41,
  "byDestination": [
    {
      "destinationId": "019b1f6c-9d3e-7a10-b2c4-5d6e7f8091a2",
      "count": 38,
      "groups": [
        {
          "category": "auth_rejected",
          "scope": "destination",
          "count": 37,
          "firstFailedAt": "2026-03-01T14:02:11.408Z",
          "lastFailedAt": "2026-03-01T14:49:30.277Z"
        },
        {
          "category": "payload_rejected",
          "scope": "event",
          "count": 1,
          "firstFailedAt": "2026-03-01T14:05:02.913Z",
          "lastFailedAt": "2026-03-01T14:05:02.913Z"
        }
      ]
    },
    {
      "destinationId": "019b1f6d-0b7e-7c20-9a41-2e3f4a5b6c7d",
      "count": 3,
      "groups": [
        {
          "category": "timeout",
          "scope": "destination",
          "count": 3,
          "firstFailedAt": "2026-03-01T13:20:45.016Z",
          "lastFailedAt": "2026-03-01T13:31:12.550Z"
        }
      ]
    }
  ]
}
```

- **It counts the deliveries that `GET /api/stats` counts as failed,** which a retry or a replay
  has not repeated, with the destinations in the same order. A delivery is in the group of the
  category of its latest attempt, and the group with the most comes first.
- **The `scope` of a group is that of its deliveries together.** It is `event` if a delivery to
  the destination succeeded between the first attempt of one of them and the time the last of
  them failed. Otherwise, if other deliveries to the destination failed too, in the group or in
  another one, it is `destination`. Otherwise the category says, as for one delivery.
- **`firstFailedAt` and `lastFailedAt` say when the first and the last of them failed.**

## What came in and how it went

`GET /api/stats/activity` counts the webhooks that arrived and the attempts that were made in a
period, part by part: the last 24 hours by the hour, the last 7 days by 6 hours, or the last 30
days by the day. The dashboard of the web UI draws them, in the time zone of your browser, for
the period that you choose there. Its address keeps the choice (`/dashboard?period=7d`).
[The API](api.md#the-activity) has the parameters. This is the answer for the last 24 hours,
with one of its 24 parts:

```json
{
  "period": "24h",
  "timeZone": "Europe/Berlin",
  "parts": [
    {
      "start": "2026-03-01T11:00:00Z",
      "end": "2026-03-01T12:00:00Z",
      "events": [
        {"sourceId": "019b1f6c-7d2a-7c40-9e1b-3a4b5c6d7e8f", "count": 42},
        {"sourceId": "019b1f6c-8e1f-7b20-a3d5-6e7f8091a2b3", "count": 3}
      ],
      "attempts": {"succeeded": 51, "otherStatus": 4, "noAnswer": 1}
    }
  ]
}
```

- **`parts` covers the period, the earliest part first.** The last part has the moment of the
  request in it, and ends after it. A part begins at a whole hour of the clock of `timeZone`:
  every hour, at 0, 6, 12 and 18 o'clock, or at midnight. When that clock is put forward or
  back, a part with the hour that it skips or has twice is an hour shorter or longer.
- **`events` counts the webhooks that each source stored in the part,** the source with the
  most first. A source that stored none is left out, and so is a duplicate, which Postfly does
  not store.
- **`attempts` counts the attempts to send a delivery that were made in the part.** The
  destination answered `succeeded` ones with a 2xx status and `otherStatus` ones with another
  status. `noAnswer` ones got none, because of a timeout, a refused connection or an address
  that [Postfly does not send to](#where-postfly-sends). A delivery that is retried has an
  attempt for each time that it is sent. The success rate of the dashboard is the share of
  the attempts that succeeded, not of the deliveries.
- **The numbers are counted when you ask.** A request reads the webhooks and the attempts of
  the period, so the longer the period and the more arrived in it, the longer it takes. Postfly
  deletes [old events](configuration.md#old-events) with their attempts, so a period that goes
  back further than that has nothing in its first parts.

## Sending again

A delivery that has ended is final: Postfly never sends it again by itself. You can ask for
it, in the web UI or through the API, in two ways. Both store a new delivery and leave the
old one as it is, with its attempts, so that an event keeps the whole story of what happened
to it. Every new delivery names the delivery that it repeats.

| | Replay an event | Retry a failed delivery |
|---|---|---|
| What is sent again | The event, through every enabled connection of its source, or through the connections that you name. | One delivery that failed: the same event through the same connection. |
| Filter rules and `enabled` | Count as they are now, as if the event had just arrived. A delivery that the rules keep out is stored as filtered. | Do not count. The delivery was routed when the event arrived. |
| How often | As often as you ask. Two replays send the event twice. | Once. If the retry fails too, the retry is the one to retry. |
| The request | `POST /api/events/{id}/replay` | `POST /api/deliveries/{id}/retry` |

A replay goes through every enabled connection of the source when the request has no body.
To replay through some of them, name them:

```json
{"connectionIds": ["019b1f6d-02aa-7e61-8c0f-1a2b3c4d5e6f"]}
```

The source can have connections that it did not have when the event arrived. A replay goes
through those too.

### Retrying everything that failed at a destination

`POST /api/deliveries/bulk-retry` retries the failed deliveries to one destination: all of
them, or those that failed in a time range. [`GET /api/stats`](#what-waits-and-what-failed)
says how many there are at each destination.

```json
{
  "destinationId": "019b1f6c-9d3e-7a10-b2c4-5d6e7f8091a2",
  "from": "2026-03-01T00:00:00Z",
  "to": "2026-03-02T00:00:00Z"
}
```

- **`from` and `to` can be left out.** They go by when a delivery failed: at `from` or later,
  and before `to`.
- **Nothing is retried twice.** A failed delivery that was sent again already, by a retry or
  by a replay of its event, is left out. So it is safe to ask again when an answer got lost.
- **The answer says how many deliveries were retried.** They are in the queue then. What the
  destination makes of them shows at their events.

The web UI has a page for this, **Failed deliveries**. It lists the destinations where
deliveries failed, with how many and when, and retries them at a destination: all of them, or
those that failed in the last 15 minutes, hour, 24 hours or 7 days.

### What the destination gets

A new delivery is sent like any other, when the worker takes it off the queue. Its request has
the same body and the same headers of the event, and:

- **A new `Postfly-Delivery-Id`.**
- **`Postfly-Attempt` counts from `1` again.** The delivery has every attempt of the retry
  policy to go.
- **The same `Postfly-Event-Id` and the same `Idempotency-Key`**, because it is the same
  event through the same connection.

A destination that remembers the `Idempotency-Key` of what it has handled answers an event
that it knows with `200` and does not handle it again. That is what you want from a retry. A
destination that must handle a replayed event once more can tell the replay by its new
`Postfly-Delivery-Id`.

## A test request

Postfly can send a test request to a destination, to show whether the destination can be
reached and what it answers. A test request carries no event:

```http
POST /hooks/billing HTTP/1.1
Content-Type: application/json
Authorization: Bearer the-token-of-the-destination
Postfly-Test: true
Connection: close
Host: billing.example.com
Content-Length: 85
User-Agent: Postfly

{"type":"postfly.test","message":"A test request from Postfly. It carries no event."}
```

- **It is sent like a delivery.** It has the headers of the destination, it is signed if the
  destination has a signing secret, it goes by the destination's timeout, and Postfly checks
  the address first. So a test shows whether the destination takes the token and the
  signature.
- **It says that it is a test.** It has the header `Postfly-Test: true`, which no source and
  no destination can set, and none of the headers that name an event or a delivery.
- **Nothing of it is kept.** It is not a delivery: it is not tried again, and it counts for
  neither limit of the destination, the requests under way at once and the deliveries in a
  minute.
- **A paused destination gets it too.** That is how to try a destination before it is
  resumed.

Send one from the page of the destination in the web UI, or through the API with
`POST /api/destinations/{id}/test` (see [Destinations](api.md#destinations)). The answer says
whether the destination took the request as a delivery counts it, the status of its answer,
how long it took, and the start of the body of its answer.
