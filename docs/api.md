---
title: The API
description: The API of Postfly, for the web UI and for programs with an API key. How to get in, the
  rules of every request, the errors and the fields.
---

# The API

Everything that Postfly can be asked and told goes through its API, under `/api/`. The web UI
uses nothing else, and a program can use the same API with an API key.

Webhooks do not go to the API. They go to the URL of a source, `/in/...`, which is open to
whoever sends them. The API is for the admin.

The API describes itself in [an OpenAPI document](#the-openapi-document), which has every URL
and every field. This guide says what the document does not: how to get in, the rules that
every request goes by, and what the fields mean.

## Getting in

There are two ways in: a sign-in, for a person in a browser, and an API key, for a program.

| | A sign-in | An API key |
|---|---|---|
| The request has | The cookie `postfly_session` | The header `Authorization: Bearer pf_...` |
| A request that changes something needs | [The CSRF token](#the-csrf-token) too | The scope `write` |
| It ends | After 30 days, after 7 days without a request, or with a sign-out | When the key is revoked |
| It can manage the API keys | Yes | No |

A request with neither is answered with `401`. Four URLs are open, because they are the way to
a sign-in: `/api/auth/session`, `/api/auth/login`, `/api/auth/logout` and `/api/auth/setup`.

### An API key

> [!NOTE]
> Coming in the next release: the scopes of a key. Until then, every key may read and write.

```sh
curl -H 'Authorization: Bearer pf_...' http://localhost:8080/api/sources
```

- **A key is shown once.** It is `pf_` and 43 letters and digits. The answer to the request
  that creates a key has it, and no other answer ever does: Postfly keeps a hash of the key
  and its first characters (`prefix`), to tell the keys in the list apart. A key that is lost
  cannot be shown again. Revoke it and create another one.
- **A request with a key is answered by its key alone.** A cookie that comes with it counts
  for nothing. A key that is wrong or revoked is answered with `401`, whatever the request
  asks for.
- **A key has scopes, which say what it may do: `read`, `write` or both.** `read` lets it ask
  for everything that only reads: every `GET`, [the test of filter rules](#a-test-of-filter-rules)
  and [the explanation of a failure](#an-explanation-of-a-failure), which change nothing.
  `write` lets it change things: every other `POST`, `PATCH` and `DELETE`. A request that takes
  a scope that its key does not have is answered with `403` and the code `insufficient_scope`,
  and `details.scope` names the scope. The OpenAPI document names the scope of every operation.
- **A new key may only read, unless its request names its scopes.** The scopes of a key stay as
  they were made. For a key that may do more or less, create another one and revoke this one.
  A key that was created before keys had scopes may read and write, as it could before.
- **No key can manage keys, whatever its scopes.** `/api/api-keys` takes a sign-in and answers a
  key with `403`. A key that could create keys would outlive its own revocation.
- **A revoked key lets nobody in from the next request on**, at every instance of Postfly. It
  stays in the list, with the time it was revoked at (`revokedAt`).
- **`lastUsedAt` says when a key was last used**, to the minute: Postfly notes the use of a
  key once a minute at most.

| Request | What it does |
|---|---|
| `GET /api/api-keys` | Lists every key, the newest first, the revoked ones too. |
| `POST /api/api-keys` | Creates a key. The body names it and what it may do: `{"name": "deploy script", "scopes": ["read", "write"]}`. Without `scopes`, the key may only read. The answer has the `key`. |
| `DELETE /api/api-keys/{id}` | Revokes a key. Revoking a key twice is fine. |

### The first key

A key is created by the admin who is signed in. In the web UI, that is **Settings**, where
the keys are listed and revoked too. Its form asks what the key may do: **Read only**, the
choice it starts with, or **Read and write**. The list shows it under **Access**. From a
terminal, it takes a sign-in with `curl`:

```sh
POSTFLY=http://localhost:8080

# 1. Ask who is signed in. The answer sets the cookie with the CSRF token.
curl -s -o /dev/null -c cookies.txt $POSTFLY/api/auth/session
token() { awk '$6 == "XSRF-TOKEN" { print $7 }' cookies.txt; }

# 2. Sign in. The answer sets the cookie of the sign-in, and a new CSRF token.
curl -s -b cookies.txt -c cookies.txt -H "X-XSRF-TOKEN: $(token)" \
  -H 'Content-Type: application/json' \
  -d '{"email": "admin@example.com", "password": "the password of the admin"}' \
  $POSTFLY/api/auth/login

# 3. Create the key. The answer shows it, this once.
curl -s -b cookies.txt -H "X-XSRF-TOKEN: $(token)" \
  -H 'Content-Type: application/json' \
  -d '{"name": "deploy script", "scopes": ["read", "write"]}' \
  $POSTFLY/api/api-keys

# 4. Sign out, and delete the cookies.
curl -s -b cookies.txt -H "X-XSRF-TOKEN: $(token)" -X POST $POSTFLY/api/auth/logout
rm cookies.txt
```

### A sign-in

| Request | What it does |
|---|---|
| `GET /api/auth/session` | Says who is signed in (`user`, or `null` for nobody), and whether the instance still has no admin (`setupRequired`). |
| `POST /api/auth/login` | Signs in. The body is `{"email": "...", "password": "..."}`. |
| `POST /api/auth/logout` | Ends this sign-in. The sign-ins of other browsers stay. |
| `POST /api/auth/setup` | Creates the admin of a new instance and signs in. The body is that of a sign-in. |

- **A sign-in is a cookie**, `postfly_session`. No script can read it (`HttpOnly`), the browser
  does not send it with the requests of another site (`SameSite=Lax`), and over HTTPS it is
  sent over HTTPS only (`Secure`). Behind a reverse proxy, that takes
  [`POSTFLY_TRUSTED_PROXIES`](configuration.md#behind-a-reverse-proxy).
- **A sign-in that fails does not say why.** A wrong password and an email address that nobody
  has are answered the same, with `401`.
- **Too many failed sign-ins are answered with `429`**, see
  [Too many failed sign-ins](configuration.md#too-many-failed-sign-ins). The header
  `Retry-After` and `details.retryAfterSeconds` of the answer say how long to wait, in seconds.
- **The setup works once.** While an instance has no admin, anyone who reaches it can create
  the account, see [Without the two variables](configuration.md#without-the-two-variables).
  Once there is one, the setup is answered with `409`.

### The CSRF token

A request that changes something (`POST`, `PATCH`, `DELETE`) and has no API key must show that
it comes from a page of Postfly and not from another site. It does that with the CSRF token:

1. The API sets the cookie `XSRF-TOKEN` with its answer to whoever does not have one.
2. The request sends the value of that cookie back in the header `X-XSRF-TOKEN`.

A page of another site can make a browser send a request to Postfly, with the cookies, but it
cannot read a cookie of Postfly, so it cannot set the header.

- A request without the header, or with another value than the cookie has, is answered with
  `403`. That goes for the sign-in, the sign-out and the setup too.
- A sign-in and a sign-out replace the token. Read the cookie when a request is sent, and do
  not keep its value.
- A request with an API key needs no token: no browser adds a key to a request by itself.

## Requests

- **A body is JSON**, in UTF-8, sent with `Content-Type: application/json`. Anything else is
  answered with `415`. A body of more than 1 MiB is answered with `413`.
- **A field that the URL does not take is refused.** So a field with a misspelled name is not
  answered as if it had worked. The answer names the field.
- **No value is turned into another kind.** `"5"` is no number and `5` is no text, `"true"` is
  not `true`.
- **A new thing gets a default for every field that the request leaves out** or sends as
  `null`. The tables below have the defaults.
- **A change (`PATCH`) changes the fields that it names** and leaves the others as they are.
  `null` takes away what a thing can be without, such as a secret, and is refused for the
  rest.
- **A setting that is an object or a list is replaced as a whole**: the options of a verifier,
  the filter rules, the retry policy. What the new one leaves out gets its default, not what
  was there before. The headers of a destination are the one exception, see
  [Destinations](#destinations).
- **A URL that takes no body refuses one that has fields**, such as `/pause` or `/retry`.
- **A query parameter that the URL does not take is refused**, and so is one that is there
  twice. So a misspelled parameter is not answered with a list that looks narrowed. A query
  string that cannot be read, such as `?q=%zz`, is refused too.
- **An id is a UUID.** An id in the URL that cannot be one is answered with `404`, like the id
  of nothing.
- **A time is written with its time zone**, as ISO 8601 has it: `2026-01-31T12:00:00Z` or
  `2026-01-31T13:00:00+01:00`. The times in an answer are in UTC.

## Answers

| Status | Meaning |
|---|---|
| `200` | The answer has what was asked for, or the thing as it is after the change. |
| `201` | The thing was created. The answer has it. |
| `204` | Done, and there is nothing to say: after a deletion or a sign-out. |

- **Every field of an answer is always there.** One that has no value is `null`.
- **A list is an object with the list in `items`.**
- **The list of events comes a page at a time**, see [Events](#events). The other lists are
  whole.

## Errors

Every error of the API has one form:

```json
{
  "error": {
    "code": "invalid_input",
    "message": "A slug has 3 to 64 characters: lowercase letters, digits and hyphens.",
    "details": {"field": "slug"}
  }
}
```

- **`code`** names the kind of error, for a program. It stays the same from release to release.
- **`message`** says what is wrong, for a person. It is safe to show: it never has a secret
  or a value that the request sent.
- **`details`** has what else a program can use. It is always an object, and empty when there
  is nothing to add.

| Status | Code | When |
|---|---|---|
| `400` | `invalid_input` | A value cannot be used. If it is the value of one field or of one query parameter, `details.field` names it. |
| `400` | `invalid_body` | The body is missing, or it cannot be read as what the URL takes: it is no JSON, or no JSON object. |
| `401` | `unauthenticated` | The request has no sign-in and no API key. |
| `401` | `invalid_api_key` | The API key is wrong, or it was revoked. |
| `401` | `invalid_credentials` | A sign-in with a wrong email address or a wrong password. |
| `403` | `csrf_token_invalid` | The request has no [CSRF token](#the-csrf-token), or not the one of its cookie. |
| `403` | `forbidden` | The request has an API key, and asks for what takes a sign-in. |
| `403` | `insufficient_scope` | The request has an API key that may not do this: it lacks the scope that `details.scope` names. |
| `404` | `not_found` | The API has nothing at this URL, or nothing with this id. |
| `405` | `method_not_allowed` | The URL does not take requests with this method. |
| `406` | `not_acceptable` | The request asks for an answer that is no JSON (`Accept`). |
| `409` | `setup_done` | A setup of an instance that has its admin. |
| `409` | `slug_taken` | Another source has this slug. `details.field` is `slug`. |
| `409` | `destination_in_use` | A destination that a connection uses cannot be deleted. Delete its connections first. |
| `409` | `headers_unreadable` | The headers of a destination cannot be changed one by one, because they were stored with another encryption key. Take them all away with `null` and set them again. |
| `409` | `no_enabled_connection` | A replay of an event whose source has no enabled connection. |
| `409` | `delivery_not_failed` | A retry of a delivery that did not fail, or a diagnosis or an explanation of a delivery whose latest attempt did not fail. |
| `409` | `delivery_already_repeated` | A retry of a delivery that was sent again already. |
| `409` | `ai_disabled` | A request of [an AI feature](#ai) while the AI features are off. |
| `413` | `body_too_large` | The body has more than 1 MiB. |
| `415` | `unsupported_media_type` | The body is not sent as JSON (`Content-Type`). |
| `429` | `too_many_sign_in_attempts` | Too many sign-ins have failed. `details.retryAfterSeconds` says how long to wait. |
| `429` | `ai_feature_limit` | An AI feature asked the model more than 20 times in a minute. `details.retryAfterSeconds` says how long to wait. |
| `429` | `ai_daily_limit` | The requests of the day to the model went, as many as `POSTFLY_AI_DAILY_REQUEST_LIMIT` lets go. `details.retryAfterSeconds` is the time until the day of UTC is over. |
| `500` | `internal_error` | Postfly failed. Its log says how. The answer does not. |
| `502` | `ai_unreachable` | The provider of the model could not be reached. |
| `502` | `ai_refused` | The provider answered with an error, such as for a key that it does not take. `details.status` is its status. |
| `502` | `ai_invalid_answer` | The model answered with no JSON, or not with the JSON that the feature asked for, such as filter rules that a connection cannot have, and again when it was asked once more. |
| `503` | `ai_rate_limited` | The provider has too many requests. `details.status` is its status, and `details.retryAfterSeconds` the wait that it asked for, if it did. |
| `504` | `ai_timeout` | The model did not answer within `POSTFLY_AI_TIMEOUT_MS`. |

A request that the server cannot read at all, such as one with a URL of more than 8,000
characters, is answered before the API sees it, and not in this form.

A `502`, `503` or `504` says that the provider of the model failed, and not Postfly. The message
is Postfly's, never the words of the provider, which can repeat a part of its key.

## Sources

A source is where the webhooks of one sender come in: at `/in/` and the slug of the source,
for example `https://postfly.example.com/in/shop-orders`.

| Request | What it does |
|---|---|
| `GET /api/sources` | Lists the sources, the oldest first. |
| `POST /api/sources` | Creates a source. |
| `GET /api/sources/{id}` | Shows one source. |
| `PATCH /api/sources/{id}` | Changes a source. |
| `DELETE /api/sources/{id}` | Deletes a source, with its connections, its events and their deliveries. |
| `POST /api/sources/{id}/rotate-secret` | Gives the source a new secret that Postfly makes. The answer shows it (`secret`), this once. |

### The fields of a source

| Field | Default | Meaning |
|---|---|---|
| `name` | none, required | What the source is called. Up to 100 characters, on one line. |
| `verifier` | none, required | How a webhook is checked: `none`, `hmac`, `github` or `stripe`. See [Verifiers](#verifiers). |
| `slug` | a random one | The end of the URL: 3 to 64 lowercase letters, digits and hyphens. No two sources have the same one. |
| `verifierConfig` | `{}` | The options of the verifier. See [Verifiers](#verifiers). |
| `secret` | none | The secret that the sender signs its webhooks with. Up to 1,000 characters. |
| `dedupeMode` | `provider_id` | How a webhook that is sent twice is recognized. See [Dedupe modes](#dedupe-modes). |
| `dedupeHeader` | none | The header for the dedupe mode `header`. |
| `enabled` | `true` | A source that is not enabled answers its webhooks with `404` and stores nothing. |

- **The slug is all that protects a source with the verifier `none`.** Whoever knows the URL
  can send to it. Leave the slug to Postfly, which makes one that cannot be guessed, or use a
  verifier.
- **No answer shows the secret.** `secretSet` says whether the source has one, and
  `secretHint` has its last 4 characters, to recognize it by. A secret of fewer than 16
  characters shows nothing.
- **A change to another verifier starts with no options**, unless it names them. The secret
  stays.
- **A change to another dedupe mode takes the dedupe header away.**

### Verifiers

| Verifier | What it checks | Options |
|---|---|---|
| `none` | Nothing. Every request is stored. | None |
| `github` | The signature in `X-Hub-Signature-256`, as GitHub signs. | None |
| `stripe` | The signature and the timestamp in `Stripe-Signature`, as Stripe signs. | `toleranceSeconds`: how many seconds the timestamp may be from the current time. `300` by itself. |
| `hmac` | An HMAC of the body, in a header of your choosing. | See [below](#the-options-of-the-hmac-verifier). |

A webhook whose signature is missing or wrong is answered with `401`, and nothing of it is
stored. A source with a verifier other than `none` and without a secret refuses every webhook.

### The options of the hmac verifier

| Option | Default | Meaning |
|---|---|---|
| `header` | none, required | The header that has the signature, such as `X-Signature`. |
| `algorithm` | `sha256` | The hash of the HMAC: `sha1`, `sha256` or `sha512`. |
| `encoding` | `hex` | How the signature is written: `hex` or `base64`. |
| `prefix` | none | What the value of the header has before the signature, such as `sha256=`. |

### Dedupe modes

A sender that gets no answer in time sends a webhook again. A source stores a webhook that it
knows only once: the sender gets the id of the first event again, with the header
`Postfly-Duplicate: true`, and nothing is delivered a second time.

| Mode | A webhook is known by |
|---|---|
| `provider_id` | The id that the provider gives it: the header `X-GitHub-Delivery` for `github`, the `id` in the body for `stripe`. The verifiers `hmac` and `none` know no such id, so nothing is recognized. |
| `body_hash` | Its body. Two webhooks with the same bytes are one. |
| `header` | The value of the header that `dedupeHeader` names, such as `X-Request-Id`. |
| `none` | Nothing. Every request is a new event. |

## Destinations

A destination is a URL that Postfly sends events to. [Deliveries](deliveries.md) says what a
request to a destination looks like.

| Request | What it does |
|---|---|
| `GET /api/destinations` | Lists the destinations, the oldest first. |
| `POST /api/destinations` | Creates a destination. |
| `GET /api/destinations/{id}` | Shows one destination. |
| `PATCH /api/destinations/{id}` | Changes a destination. |
| `DELETE /api/destinations/{id}` | Deletes a destination. One that a connection uses is refused with `409`. |
| `POST /api/destinations/{id}/pause` | Pauses a destination: nothing is sent to it, and its deliveries wait. |
| `POST /api/destinations/{id}/resume` | Ends the pause. What waited is sent. |
| `POST /api/destinations/{id}/test` | Sends [a test request](deliveries.md#a-test-request) and answers with what came of it. |

### The fields of a destination

> [!NOTE]
> Coming in the next release: `rateLimitPerMinute`, `asyncAck`, `ackTimeoutSeconds`, and a
> `timeoutMs` of more than `60000`.

| Field | Default | Meaning |
|---|---|---|
| `name` | none, required | What the destination is called. Up to 100 characters, on one line. |
| `url` | none, required | Where to send: a URL that starts with `http://` or `https://`, of up to 2,000 characters. |
| `headers` | none | Headers that every request to the destination gets, such as a token: an object with a text for each name. Up to 50. See [The headers of the destination](deliveries.md#2-the-headers-of-the-destination). |
| `signingSecret` | none | With one, Postfly signs every request, see [Checking that a request comes from Postfly](deliveries.md#checking-that-a-request-comes-from-postfly). Up to 1,000 characters. |
| `timeoutMs` | `10000` | How long an attempt may take, in milliseconds: `100` to `600000`, unless [`POSTFLY_DELIVERY_MAX_TIMEOUT_MS`](configuration.md#the-delivery-worker) allows more or less. |
| `maxConcurrency` | `5` | How many deliveries may be under way to the destination at once: `1` to `1000`. |
| `rateLimitPerMinute` | none | How many deliveries the destination may get in a minute from each instance of Postfly: `1` to `60000`. See [When a delivery is sent](deliveries.md#when-a-delivery-is-sent). `null` takes the limit away. |
| `asyncAck` | `false` | Whether the destination takes a delivery with `202` and acknowledges it later, see [Acknowledging later](deliveries.md#acknowledging-later). |
| `ackTimeoutSeconds` | `1800` | How long the destination has for an acknowledgement, in seconds: `10` to `86400`. |
| `paused` | `false` | The same as `/pause` and `/resume`. |

- **The headers are secrets as a whole.** An answer has their names (`headerNames`) and no
  value. Because nobody can read them back, a change sets or removes them one by one and
  leaves the others:

  ```json
  {"headers": {"X-Api-Key": "a new value", "X-Old-Token": null}}
  ```

  `"headers": null` takes them all away. `headerNames` is `null` for headers that Postfly
  cannot read, because they were stored with another encryption key.
- **No answer shows the signing secret.** `signingSecretSet` and `signingSecretHint` are what
  `secretSet` and `secretHint` are for a source.
- **A destination that is saved is not checked for where it leads.** Whether Postfly may send
  to an address is decided when a request is sent, see
  [Where Postfly may send](configuration.md#where-postfly-may-send).

## Connections

A connection sends the events of one source to one destination. A source can have several, and
so can a destination.

| Request | What it does |
|---|---|
| `GET /api/connections` | Lists the connections, the oldest first. `?source=<id>` and `?destination=<id>` narrow the list. |
| `POST /api/connections` | Creates a connection. |
| `GET /api/connections/{id}` | Shows one connection. |
| `PATCH /api/connections/{id}` | Changes a connection. |
| `DELETE /api/connections/{id}` | Deletes a connection, with its deliveries. The events stay. |
| `POST /api/connections/test-filter` | Holds filter rules against the recent events of a source, and saves nothing. See [A test of filter rules](#a-test-of-filter-rules). |

### The fields of a connection

| Field | Default | Meaning |
|---|---|---|
| `sourceId` | none, required | The source. |
| `destinationId` | none, required | The destination. |
| `name` | none | What the connection is called. Up to 100 characters, on one line. |
| `filterRules` | `[]` | Which events go to the destination, see [Filters](filters.md). Without rules, all of them. |
| `retryPolicy` | see [Retries](retries.md#the-retry-policy) | How often and when a delivery is tried again. |
| `enabled` | `true` | A connection that is not enabled gets no events. |

- **A connection keeps its source and its destination.** A change cannot name another one.
  Create another connection instead.
- **The filter rules and `enabled` count when an event arrives.** A change does nothing to the
  deliveries of the events that came before it.
- **The retry policy counts when an attempt has failed.** A change applies to every delivery
  of the connection that is still under way.

### A test of filter rules

> [!NOTE]
> Coming in the next release: the test of filter rules.

`POST /api/connections/test-filter` holds filter rules against the most recent events of a
source, as a connection with them would, and saves nothing. The rules are checked as those of a
connection, and matched against the headers and the body that each event was stored with, as
when it arrived. So the test says what a connection with the rules does with these events.

| Field | Default | Meaning |
|---|---|---|
| `sourceId` | none, required | The source whose events are tested. |
| `filterRules` | none, required | The rules to test, as a connection has them. `[]` or `null` is no rules, which every event matches. |
| `sampleSize` | `100` | How many of the most recent events, from 1 to 500. |

The answer has:

- `evaluated`: how many events the rules were held against. That is fewer than `sampleSize`
  when the source has fewer events.
- `matched`: how many of them match every rule and would go to the destination. The others
  would be filtered.
- `sampleMatchedIds` and `sampleUnmatchedIds`: the ids of up to 10 events of each kind, the
  most recent first.

The test changes nothing, so a key that may only read may ask for it, and it is not noted in
the audit log, as no other read is.

## Events

An event is a webhook that a source stored. Nothing creates or changes one through the API.
Postfly deletes an event with its deliveries once it is older than
[the setting](configuration.md#old-events) says, 90 days unless it is changed.

| Request | What it does |
|---|---|
| `GET /api/events` | Lists the events, the newest first, a page at a time. |
| `GET /api/events/{id}` | Shows one event, with its headers, its deliveries and their attempts. |
| `GET /api/events/{id}/body` | Answers with the body of the event, byte for byte. |
| `POST /api/events/{id}/replay` | Sends the event again, see [Sending again](deliveries.md#sending-again). |

### The list

| Parameter | The events that |
|---|---|
| `source` | belong to the source with this id |
| `state` | have a delivery in this state: `PENDING`, `IN_FLIGHT`, `AWAITING_ACK`, `RETRYING`, `SUCCEEDED`, `FAILED` or `FILTERED` |
| `from` | were received at this time or later |
| `to` | were received before this time |
| `q` | have this id or this dedupe key, or a header with exactly this value. Up to 500 characters. |

Several parameters narrow the list together. A value that fits nothing gives an empty list.

A page has up to `limit` events: 50 by itself, 200 at most.

```json
{
  "items": [],
  "nextCursor": "MjAyNi0wMS0zMVQxMjowMDowMFosMDE5YjFmNmQtMDJhYS03ZTYxLThjMGYtMWEyYjNjNGQ1ZTZm"
}
```

- **`nextCursor` is the way to the next page.** Send it as `cursor`, with the other
  parameters as they were. It is `null` on the last page.
- **A cursor is a place in the list**, not a number of events to skip. Events that arrive
  while you page neither show up twice nor hide another one.
- **An event in the list has no headers and no body.** `deliveryCounts` says how many
  deliveries it has in each state.

### One event

- **`verified`** says whether the verifier of the source accepted the signature. It is
  `false` for a source with the verifier `none`.
- **`headers`** are the headers that the webhook came with, in their order. One that carries a
  token, a cookie or a signature is there by its name, with `"value": null` and
  `"redacted": true`, see [Headers that are not shown](configuration.md#headers-that-are-not-shown).
- **`deliveries`** has a delivery for each connection that the event went to, the oldest
  first, each with its `attempts`. [Deliveries](deliveries.md) says what the states mean.
- **The body has a URL of its own.** It is answered as a file to save
  (`application/octet-stream`), whatever its sender said it is: a body is whatever anyone sent
  to a source, and a browser must not show it as a page of Postfly.
- **An attempt that its destination acknowledged later** has the acknowledgement: `ackStatus`
  is `succeeded`, `failed` or `expired`, `ackedAt` when it came or when Postfly found the time
  for it up, and `ackMessage` what the destination said. An attempt without one has `null` in
  the three fields. See [Acknowledging later](deliveries.md#acknowledging-later).

> [!NOTE]
> Coming in the next release: the acknowledgement of an attempt, and `AWAITING_ACK`.

## Deliveries and stats

| Request | What it does |
|---|---|
| `POST /api/deliveries/{id}/retry` | Sends a failed delivery again, see [Sending again](deliveries.md#sending-again). |
| `GET /api/deliveries/{id}/diagnosis` | Says why a delivery fails, see [Why a delivery fails](deliveries.md#why-a-delivery-fails). |
| `GET /api/deliveries/failed` | Lists the failed deliveries of each destination by why they failed, see [The failed deliveries by why they failed](deliveries.md#the-failed-deliveries-by-why-they-failed). |
| `POST /api/deliveries/bulk-retry` | Does that for the failed deliveries to one destination, see [Retrying everything that failed at a destination](deliveries.md#retrying-everything-that-failed-at-a-destination). |
| `GET /api/stats` | Says how many deliveries wait and how many failed, see [What waits and what failed](deliveries.md#what-waits-and-what-failed). |
| `GET /api/stats/activity` | Counts the webhooks and the attempts of a period, see [What came in and how it went](deliveries.md#what-came-in-and-how-it-went). |

### The activity

| Parameter | What it says |
|---|---|
| `period` | `24h`, `7d` or `30d`: the last 24 hours by the hour, the last 7 days by 6 hours, or the last 30 days by the day. `24h` by itself. |
| `timeZone` | The time zone whose hours and days the parts of the period begin at, such as `Europe/Berlin`. `UTC` by itself. |

## The instance

| Request | What it does |
|---|---|
| `GET /api/instance` | Says which Postfly this is. |

```json
{
  "version": "0.1.0",
  "publicUrl": "https://postfly.example.com",
  "retentionDays": 90,
  "mcpEnabled": true
}
```

- `version` is the version of Postfly that answers.
- `publicUrl` is the address at which Postfly is reached from outside, without a slash at its
  end. It is what `POSTFLY_PUBLIC_URL` says, see
  [The public URL](configuration.md#the-public-url). The webhooks of a source go to this
  address, `/in/` and the slug of the source.
- `retentionDays` is how many days Postfly keeps an event. After that it deletes the event with
  its deliveries. It is what `POSTFLY_RETENTION_DAYS` says, see
  [Old events](configuration.md#old-events).
- `mcpEnabled` is whether Postfly serves its MCP server, for AI agents, at `/mcp`. It is what
  `POSTFLY_MCP_ENABLED` says, see [The MCP server](configuration.md#the-mcp-server).

## AI

> [!NOTE]
> Coming in the next release: the AI features.

| Request | What it does |
|---|---|
| `GET /api/ai/status` | Says whether the AI features are on, and with what. |
| `POST /api/ai/test` | Asks the model a tiny question, to see that it answers. |
| `POST /api/ai/filters/suggest` | Asks the model for filter rules that do what a description says, and saves nothing. |
| `POST /api/deliveries/{id}/explain` | Asks the model why a delivery fails, beside its diagnosis. |

```json
{
  "enabled": true,
  "provider": "openai",
  "model": "gpt-6-luna",
  "baseUrlHost": "api.openai.com",
  "requestsToday": 12,
  "dailyLimit": 500,
  "includeValues": false,
  "redactPaths": ["$.customer.email"]
}
```

- `enabled` is whether the AI features are on, as `POSTFLY_AI_ENABLED` says, see
  [The AI features](configuration.md#the-ai-features). While they are off, `provider`, `model`,
  `baseUrlHost`, `dailyLimit`, `includeValues` and `redactPaths` are `null`.
- `provider` is whom they ask: `openai`, for the API of OpenAI or a server that answers as it
  does, or `anthropic`.
- `model` is the name of the model, as `POSTFLY_AI_MODEL` says.
- `baseUrlHost` is the host of the address that the requests go to, with its port if the
  address names one. The rest of the address is not shown, and neither is the key of the
  provider.
- `requestsToday` is how many requests went to the model today, in UTC, from all instances.
- `dailyLimit` is how many may go on a day, as `POSTFLY_AI_DAILY_REQUEST_LIMIT` says.
- `includeValues` is whether the values of webhooks go to the model, masked, as
  `POSTFLY_AI_INCLUDE_VALUES` says. While it is `false`, their shape goes alone.
- `redactPaths` are the places in the JSON of a body whose values never go, as
  `POSTFLY_AI_REDACT_PATHS` names them.

### A test of the model

`POST /api/ai/test` takes no fields. It asks the model for a word, with no data of a webhook, and
answers what came back:

```json
{
  "model": "gpt-6-luna",
  "durationMs": 812,
  "requests": 1,
  "inputTokens": 61,
  "outputTokens": 9,
  "reply": "pong",
  "sent": {
    "prompt": "test.v1",
    "system": "You check that Postfly, a webhook gateway, can reach you. Answer with …",
    "user": "Answer with the word pong."
  }
}
```

- A test costs a request of the daily limit, so it takes the scope `write`. While the AI features
  are off, it is answered `409` with `ai_disabled`, and when the model gives no answer, with one
  of the errors `ai_` of [Errors](#errors).
- `model` is the model that answered, as the provider names it, which can be more exact than
  `POSTFLY_AI_MODEL`.
- `durationMs` is how long it took. `requests` is `2` when the first answer could not be used
  and the model was asked once more, as every AI feature does.
- `inputTokens` and `outputTokens` are what the provider counted, of both requests, or `null`
  if it did not say.
- `reply` is the word that the model answered, at most 100 characters of it.
- `sent` is what went to the model, as it went: `prompt` names the instructions and their
  version, `system` is their text, and `user` is the message. The web UI shows it as "What's
  sent to the model".

### A suggestion of filter rules

`POST /api/ai/filters/suggest` asks the model for filter rules that deliver what a description
says, for a connection of the source, and saves nothing. The model is told the description, the
verifier of the source, and what the 50 most recent webhooks of the source were like, as
[The AI features](ai.md#a-suggestion-of-filter-rules) says.

| Field | Default | Meaning |
|---|---|---|
| `sourceId` | none, required | The source whose webhooks the rules are for. |
| `description` | none, required | What the connection is to deliver, in words, up to 1000 characters. |

```json
{
  "filterRules": [
    {"header": "X-GitHub-Event", "op": "eq", "value": "push"},
    {"path": "$.ref", "op": "eq", "value": "refs/heads/main"}
  ],
  "explanation": "Pushes to the main branch.",
  "unsupported": null,
  "preview": {
    "evaluated": 3,
    "matched": 1,
    "sampleMatchedIds": ["01980f6e-7a1b-7c3d-9e4f-5a6b7c8d9e0f"],
    "sampleUnmatchedIds": [
      "01980f6e-9b2c-7d4e-8f5a-6b7c8d9e0f1a",
      "01980f6e-8c3d-7e5f-9a6b-7c8d9e0f1a2b"
    ]
  },
  "model": "gpt-6-luna",
  "durationMs": 2406,
  "requests": 1,
  "inputTokens": 1812,
  "outputTokens": 96,
  "sent": [
    {
      "prompt": "filter-suggestion.v1",
      "system": "You suggest filter rules for a connection of Postfly, a webhook gateway. …",
      "user": "The admin describes the webhooks that the connection is to deliver: …"
    }
  ]
}
```

- A suggestion costs requests of the daily limit, so it takes the scope `write`. While the AI
  features are off, it is answered `409` with `ai_disabled`, once its fields have been checked,
  and when the model gives no answer, with one of the errors `ai_` of [Errors](#errors).
- `filterRules` are the rules, as a connection takes them. They are checked as those of a
  connection: when a connection could not have them, the model is asked once more, and told
  what was wrong. When its second answer cannot be used either, the suggestion is answered
  `502` with `ai_invalid_answer`, and the message says what was wrong with the rules.
- `explanation` is what the rules deliver, in the words of the model, at most 1000 characters.
- `unsupported` is `null` when the rules do what the description says. Otherwise it is why they
  cannot, in the words of the model, and `filterRules` is `[]`: the rules of a connection are all
  to match, so what needs one of two conditions at two places takes two connections.
- `preview` is what the rules make of the 100 most recent events of the source, as
  [A test of filter rules](#a-test-of-filter-rules) answers it, or `null` with `unsupported`.
- `model`, `durationMs`, `requests`, `inputTokens` and `outputTokens` are as in
  [A test of the model](#a-test-of-the-model), for both requests when there were two.
- `sent` is what went to the model, as it went: the first prompt, and the prompt that asked once
  more with what was wrong with the rules, if there was one.

Nothing is saved: a connection has the rules only when they are saved as its own, with
`PATCH /api/connections/{id}` or in the web UI.

### An explanation of a failure

`POST /api/deliveries/{id}/explain` asks the model why a delivery fails, beside
[its diagnosis](deliveries.md#why-a-delivery-fails), and keeps the answer. The model is told the
diagnosis, the latest attempts and how the deliveries to the destination went, as
[The AI features](ai.md#an-explanation-of-a-failure) says.

| Field | Default | Meaning |
|---|---|---|
| `regenerate` | `false` | Whether to ask the model again, also when an explanation is kept for the attempts of the delivery. |

```json
{
  "deliveryId": "019b1f6d-2a4c-7e10-8b3f-9c0d1e2f3a4b",
  "attemptCount": 3,
  "summary": "billing-api refused all 3 attempts with 401, and answered that the token expired.",
  "likelyCause": "The token in the Authorization header of the destination has expired.",
  "suggestedFixes": [
    "Set a new token in the Authorization header of the destination.",
    "Retry the failed deliveries to billing-api once a test request gets through."
  ],
  "confidence": "high",
  "cached": false,
  "createdAt": "2026-03-01T14:06:40.118Z",
  "model": "gpt-6-luna",
  "durationMs": 3120,
  "requests": 1,
  "inputTokens": 2240,
  "outputTokens": 118,
  "sent": [
    {
      "prompt": "failure-explanation.v1",
      "system": "You explain why a delivery of Postfly, a webhook gateway, fails. …",
      "user": "Postfly could not deliver a webhook to a destination, and the admin asks you why. …"
    }
  ]
}
```

- It changes nothing of Postfly, so it takes the scope `read`, and an agent with a key that may
  only read can ask for it. A question to the model costs a request of the daily limit. While
  the AI features are off, it is answered `409` with `ai_disabled`, once the delivery has been
  found, and when the model gives no answer, with one of the errors `ai_` of [Errors](#errors).
- A delivery without an attempt, or whose latest attempt did not fail, has nothing to explain. It
  is answered `409` with `delivery_not_failed`, as for its diagnosis.
- **An explanation is kept, for the number of attempts of the delivery.** When it is asked for
  again, the one that is kept is answered, with `cached` `true`, and no model is asked. After
  another attempt of the delivery, or with `regenerate` `true`, the model is asked again, and its
  answer is kept in the place of the one before. It goes with the delivery.
- `summary`, `likelyCause` and `suggestedFixes` are in the words of the model, at most 1000
  characters each, and at most 5 fixes. `confidence` is `low`, `medium` or `high`, as the model
  says.
- `createdAt` is when the model answered. `model`, `durationMs`, `requests`, `inputTokens` and
  `outputTokens` are those of that question, as in [A test of the model](#a-test-of-the-model),
  and `sent` is what went to the model, as it went.

## The audit log

> [!NOTE]
> Coming in the next release: the audit log.

Postfly notes who did what through the API: every change that was done, every refusal of a user
who is signed in or of a key that is valid, and every sign-in that failed. A request that Postfly
answered with `401` is not noted, and neither is one that the API refused as one that it cannot
use, such as a field that a source does not have: anyone can send those. Postfly deletes an entry
once it is older than [the setting](configuration.md#old-entries-of-the-audit-log) says, 90 days
unless it is changed.

The web UI shows the audit log under **Settings**, at **Activity**. The page of an event has the
entries about the event and its deliveries, such as a replay or a refused retry.

| Request | What it does |
|---|---|
| `GET /api/audit-log` | Lists the entries of the audit log, the newest first, a page at a time. |

### The entries of the log

| Parameter | The entries that |
|---|---|
| `actorType` | were done by `user`, `api_key`, `mcp` or `system` |
| `action` | are of this action, see [Actions](#actions) |
| `targetType` | were done to a thing of this kind: `user`, `api_key`, `source`, `destination`, `connection`, `event` or `delivery` |
| `targetId` | were done to the thing with this id |
| `result` | came to `ok`, `denied` or `error` |
| `event` | were done to the event with this id, or to one of its deliveries |
| `from` | were noted at this time or later |
| `to` | were noted before this time |

Several parameters narrow the list together. A value that fits nothing gives an empty list.

A page has up to `limit` entries: 50 by itself, 200 at most. The pages go on as those of the
[events](#the-list) do: send `nextCursor` as `cursor`, with the other parameters as they were.

```json
{
  "id": "019b1f6d-02aa-7e61-8c0f-1a2b3c4d5e6f",
  "at": "2026-01-31T12:00:00.123456Z",
  "actorType": "api_key",
  "actorId": "019b1f6c-11aa-7c20-9d0e-0a1b2c3d4e5f",
  "actorLabel": "pf_Ab12Cd34",
  "action": "delivery.retry",
  "targetType": "delivery",
  "targetId": "019b1f6b-7f00-7a10-8b2c-3d4e5f6a7b8c",
  "result": "ok",
  "details": {
    "eventId": "019b1f6a-5e00-7b20-9c3d-4e5f6a7b8c9d",
    "retryId": "019b1f6d-02a9-7d00-8e4f-5a6b7c8d9e0f"
  }
}
```

- **`actorType`** is who did it: a `user`, an `api_key`, an AI agent through the MCP server
  (`mcp`, by its API key), or Postfly itself, `system`. `actorId` is the id of the user or of
  the key, and `actorLabel` the email address of the user or the prefix of the key. A sign-in
  that failed for an address that no account has has neither: the address that was typed is
  not kept.
- **An agent** is noted twice for a change: the change, as `mcp`, and the call of its tool,
  `mcp.tool_call`. A tool that only reads is noted once, as its call. A call whose arguments do
  not fit the tool is not noted, as a request that the API cannot use is not.
- **`action`** is what was done, or asked for. `targetType` and `targetId` are the thing that it
  was done to: a new thing, or the thing in the URL. `targetId` is `null` where there is no such
  thing, such as a refused request whose URL has no id.
- **`result`** is `ok` for what was done, `denied` for what the caller may not do and for a
  sign-in that failed, and `error` for what Postfly failed at, by a fault of its own, and for a
  question to the model that got no answer that could be used.
- **`details`** has ids, counts and the names of fields, never a value that was sent: no
  secret, no body and nothing that a webhook brought. For a question to the model, it has the
  names of the feature and of the model, and never what went to the model or came back. A
  refusal and a fault have the `operation` of the request, and a refusal of a key that lacks a
  scope has the `scope`.

### Actions

| Action | What was done | Its details |
|---|---|---|
| `user.setup` | The first admin was created, by the setup. | |
| `user.sign_in` | A user signed in, or tried to. | |
| `user.sign_out` | A user signed out. | |
| `api_key.create` | A key was created. | `scopes`, what it may do |
| `api_key.revoke` | A key was revoked. | |
| `source.create` | A source was created. | |
| `source.update` | A source was changed. | `fields`, the names of the fields that the change named |
| `source.rotate_secret` | A source got a new secret. | |
| `source.delete` | A source was deleted, with its events and its connections. | |
| `destination.create` | A destination was created. | |
| `destination.update` | A destination was changed. | `fields` |
| `destination.pause` | A destination was paused. | |
| `destination.resume` | A destination was resumed. | |
| `destination.test` | A test request was sent to a destination. | `succeeded`, and the `statusCode` of the answer if there was one |
| `destination.delete` | A destination was deleted, with its connections. | |
| `connection.create` | A connection was created. | `sourceId` and `destinationId` |
| `connection.update` | A connection was changed. | `fields` |
| `connection.delete` | A connection was deleted. | |
| `event.replay` | An event was sent again. | `count`, how many deliveries were stored |
| `delivery.retry` | A failed delivery was sent again. | `eventId`, and the `retryId` of the new delivery |
| `delivery.bulk_retry` | The failed deliveries to a destination were sent again. Its target is the destination. | `count` |
| `mcp.tool_call` | An agent called a tool of the MCP server. It has no target. | `tool`, its name; `arguments`, the names of the arguments that the tool takes and was given; `durationMs`; `toolError`, the code of the error if the tool refused what it was given; and for a key that lacks the scope, `scope` |
| `ai.request` | An AI feature asked the model. It has no target. | `feature`, the feature that asked; `provider` and `model`, as the settings name them; `prompt`, the name and the version of the instructions that went with it; `requests`, how many went, two when the first answer could not be used; `durationMs`; `inputTokens` and `outputTokens`, if the provider said; and without an answer, `aiError`, why, and the `statusCode` of the provider if it answered with an error |
| `read` | A request that only reads was refused. It has no target. | |

A question to the model is noted when it is over, by whoever asked it, with what it cost:
`ok` with an answer, and `error` without one. Its `aiError` is `unreachable`, `timeout`,
`refused`, `rate_limited`, `invalid_answer` or `daily_limit`, which a question can reach with
its second request. A question that a limit held back before it went asked nothing of the
model, and is counted in the [metrics](configuration.md#metrics) alone.

## The OpenAPI document

| Request | What it does |
|---|---|
| `GET /api/openapi.json` | Answers with the OpenAPI document of the API, as JSON. |
| `GET /api/openapi.json.yaml` | The same, as YAML. |

Like the rest of the API, the document takes a sign-in or an API key.

- It is OpenAPI 3.1, and it has every request of this guide: its fields, its parameters, its
  answers and who it lets in.
- It has no texts that explain. Those are here.
- Every request has a name of its own (`operationId`), such as `listSources`. A client that is
  generated from the document calls the requests by these names.
