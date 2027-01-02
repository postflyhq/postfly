---
title: AI features
description: Bring your own model, from OpenAI, Anthropic, OpenRouter or a server such as Ollama,
  and what Postfly sends it, what it never sends, and what it costs.
---

# AI features

> [!NOTE]
> Coming in the next release: the AI features.

Postfly can ask a language model for help with what it has received. You bring the model: a
key of OpenAI or of Anthropic, a gateway such as OpenRouter, or a model on a server of your own,
such as Ollama. The AI features are off until you turn them on, and while they are off, Postfly
asks no model.

A model is never on the way of a webhook. Postfly stores, routes and delivers every webhook as
it does without the AI features, and never does by itself what a model says.

## Turning them on

The AI features are settings of the environment, in the file `.env` next to `compose.yml`, as
the other [settings](configuration.md#the-ai-features) are. Nothing of them is stored in the
database, and the key of the provider is never shown, logged or stored. Put it in single
quotes. After a change, `docker compose up -d` starts Postfly again with the new settings.

### OpenAI

```
POSTFLY_AI_ENABLED=true
POSTFLY_AI_PROVIDER=openai
POSTFLY_AI_MODEL=gpt-6-luna
POSTFLY_AI_API_KEY='sk-...'
```

### Anthropic

```
POSTFLY_AI_ENABLED=true
POSTFLY_AI_PROVIDER=anthropic
POSTFLY_AI_MODEL=claude-haiku-5-5
POSTFLY_AI_API_KEY='sk-ant-...'
```

### OpenRouter

A gateway that answers as the API of OpenAI does is `openai`, with its address:

```
POSTFLY_AI_ENABLED=true
POSTFLY_AI_PROVIDER=openai
POSTFLY_AI_BASE_URL=https://openrouter.ai/api/v1
POSTFLY_AI_MODEL=openai/gpt-6-luna
POSTFLY_AI_API_KEY='sk-or-...'
```

Postfly asks every model for JSON that fits a schema (structured outputs), so choose a model
that the gateway offers with them. OpenRouter lists those models with the parameter
`structured_outputs`.

### Ollama, next to Postfly

Ollama runs a model on your own server, in a container of the same Compose project. Put it in a
file named `compose.override.yml` next to `compose.yml`, which Compose reads by itself:

```yaml
services:
  ollama:
    image: ollama/ollama
    restart: unless-stopped
    volumes:
      - ollama:/root/.ollama

volumes:
  ollama:
```

Then point Postfly at it in `.env`. Ollama takes no key:

```
POSTFLY_AI_ENABLED=true
POSTFLY_AI_PROVIDER=openai
POSTFLY_AI_BASE_URL=http://ollama:11434/v1
POSTFLY_AI_MODEL=qwen2.5:1.5b
```

Start both, and download the model into the volume of Ollama, about 1 GB:

```sh
docker compose up -d
docker compose exec ollama ollama pull qwen2.5:1.5b
```

Ollama is reached inside the Compose project alone, by the name of its service: the file
publishes no port of it. A small model answers in a few seconds on the processor of a server,
and a larger one answers better and takes longer.
[`POSTFLY_AI_TIMEOUT_MS`](configuration.md#the-ai-features) is how long Postfly waits for an
answer.

## Trying the connection

**Settings → AI** in the web UI shows whether the AI features are on, with which provider and
model, and how many requests went to the model today. **Test connection** asks the model for a
word, with no data of a webhook, and shows what it answered, how long that took, and what was
sent to the model. A program does the same with
[`POST /api/ai/test`](api.md#a-test-of-the-model).

When the model gives no answer, the page says why, in Postfly's words: the provider could not be
reached, did not answer in time, refused the request, had too many requests, or the model
returned an invalid answer. The errors of the API are in [The API](api.md#errors).

## A suggestion of filter rules

In the form of a connection, **Describe the filter** asks the model for
[filter rules](filters.md) that deliver what you describe, such as "only the pushes to main".
The rules fill the rows of the form, with what the model says they do and a test of them against
the 100 most recent events of the source. Nothing is saved: the connection has the rules when you
save them, as it has rules that you typed. A program asks with
[`POST /api/ai/filters/suggest`](api.md#a-suggestion-of-filter-rules).

The model is told your description, the verifier of the source, and what the 50 most recent
webhooks of the source were like, together:

- how many there were, and how many of their bodies were JSON, text, something else or empty,
- the types of event that the verifier names, with how many webhooks had each: the header
  `X-GitHub-Event` of GitHub and the `type` of a body of Stripe. A type goes when it is a name of
  up to 64 letters, digits and `._:-`, masked, and up to 50 types go,
- the names of their headers, with how many webhooks had each, but those that never go,
- the paths of their JSON bodies, with the types of the values and how many webhooks had each.

Two webhooks of GitHub, a push to `main` and a new issue, go as follows. The header of the
signature is left out, as it always is:

```json
{
  "webhooks": 2,
  "eventTypes": [
    {"type": "issues", "webhooks": 1},
    {"type": "push", "webhooks": 1}
  ],
  "headers": [
    {"name": "Content-Type", "webhooks": 2},
    {"name": "User-Agent", "webhooks": 2},
    {"name": "X-GitHub-Event", "webhooks": 2},
    {"name": "X-GitHub-Delivery", "webhooks": 2}
  ],
  "bodies": {"json": 2, "text": 0, "binary": 0, "empty": 0},
  "paths": [
    {"path": "$", "types": "object", "webhooks": 2},
    {"path": "$.ref", "types": "string", "webhooks": 1},
    {"path": "$.commits", "types": "array(1)", "webhooks": 1},
    {"path": "$.commits[*]", "types": "object", "webhooks": 1},
    {"path": "$.commits[*].id", "types": "string", "webhooks": 1},
    {"path": "$.commits[*].message", "types": "string", "webhooks": 1},
    {"path": "$.pusher", "types": "object", "webhooks": 1},
    {"path": "$.pusher.email", "types": "string", "webhooks": 1},
    {"path": "$.action", "types": "string", "webhooks": 1},
    {"path": "$.issue", "types": "object", "webhooks": 1},
    {"path": "$.issue.number", "types": "number", "webhooks": 1},
    {"path": "$.issue.title", "types": "string", "webhooks": 1}
  ]
}
```

No value of a header or a body goes, unless `POSTFLY_AI_INCLUDE_VALUES=true`: then up to 5 values
of each header and each path go too, masked as the values of a body are. A type of event goes
also without it, because it is what the rules of a connection most often go by.

Rules that a connection could not have, such as a path with `[*]`, are asked for once more, with
what was wrong with them. The rules of a connection all have to match: when what you describe
needs one of two conditions at two places, such as the pushes and every issue, the model says so
and suggests two connections.

## An explanation of a failure

On the page of an event, a delivery whose latest attempt failed says why, as Postfly finds it by
itself: [Why a delivery fails](deliveries.md#why-a-delivery-fails). With the AI features on,
**Explain this failure** asks the model too, and shows its answer as the **AI explanation**,
beside what Postfly found: what happened, what most likely causes it, what to do about it, and
how sure the model is. The answer is kept for the attempts of the delivery, so that it is asked
for once, and **Regenerate** asks again. A program asks with
[`POST /api/deliveries/{id}/explain`](api.md#an-explanation-of-a-failure), and an agent with the
tool `explain_failure` of [the MCP server](agents/mcp.md) and `withAi`.

The model is told:

- the diagnosis of Postfly: the category, whether the failure is about the delivery or about its
  destination, since when, and what the diagnosis goes by,
- the latest 10 attempts of the delivery: when, the status, how long it took, what went wrong,
  and what the destination answered, the headers of its answer and the start of its body, and the
  message of an acknowledgement. An address in these texts goes as its scheme and its host alone,
- the host of the destination, without the path and the query of its URL, and its settings: the
  timeout, the limits, whether it acknowledges later and whether it is paused,
- how many deliveries to the destination succeeded in the 24 hours up to the latest attempt, and
  how many others failed or wait for a retry,
- the body of the webhook, as [its shape](#the-shape-of-a-body), or its values masked with
  `POSTFLY_AI_INCLUDE_VALUES=true`.

Never the headers of the destination or its signing secret. What the destination answered is
always masked, as [its values](#the-values-of-a-body) are, whatever the setting says, and a
header of its answer that carries a secret goes neither with its name nor with its value.

## What is sent, and what never is

What goes to the model is the instructions of the feature and a message. The instructions are a
file of Postfly, with a version. What came from outside, such as a webhook, goes in blocks of the
message that start and end with a random word, and the message says that they are data only.
The disclosure **What's sent to the model** shows the instructions and the message as they were
sent.

Of a webhook, the names of its headers and the shape of its body go, unless you choose its
values too. Never:

- a secret of a source or of a destination, nor the headers that a destination is sent with,
- the key of the provider, but in the header that the provider reads it from,
- a header of [the headers that are not shown](configuration.md#headers-that-are-not-shown),
  nor a header in which the source checks its signature,
- a header whose name has one of the words `auth`, `token`, `secret`, `key`, `signature`,
  `password`, `cookie`, `session`, `hmac` or `credential`, also when the list of the headers
  that are not shown is set to nothing. So `Postfly-Ack-Token` never goes,
- the path of a webhook, which is the address of its source, nor its query string.

Such a header goes without its name too.

### The shape of a body

By default, a body goes as its shape: the paths of its JSON, each with the type of its values,
and how many entries a list has, in a range. This webhook:

```json
{
  "type": "invoice.paid",
  "customer": {"email": "jane@example.com", "phone": "+44 20 7946 0958"},
  "lines": [
    {"amount": 1200, "description": "Pro plan, January"},
    {"amount": 300, "description": "Extra seats"}
  ],
  "card": "4242 4242 4242 4242",
  "paid": true
}
```

goes as:

```json
{
  "format": "json",
  "bytes": 277,
  "shape": {
    "$": "object",
    "$.type": "string",
    "$.customer": "object",
    "$.customer.email": "string",
    "$.customer.phone": "string",
    "$.lines": "array(2-10)",
    "$.lines[*]": "object",
    "$.lines[*].amount": "number",
    "$.lines[*].description": "string",
    "$.card": "string",
    "$.paid": "boolean"
  }
}
```

### The values of a body

With `POSTFLY_AI_INCLUDE_VALUES=true`, the values go too, masked. Addresses of email, phone
numbers, numbers of cards, IBANs, JWTs and long keys and tokens are replaced with a word, such
as `[email]`, and a text is cut at 200 characters. The headers go with their values, masked
alike. The places that `POSTFLY_AI_REDACT_PATHS` names go as `[redacted]`, with what is inside
them. With `POSTFLY_AI_REDACT_PATHS=$.lines[*].description`, the webhook above goes as:

```json
{
  "format": "json",
  "bytes": 277,
  "values": {
    "type": "invoice.paid",
    "customer": {"email": "[email]", "phone": "[phone]"},
    "lines": [
      {"amount": 1200, "description": "[redacted]"},
      {"amount": 300, "description": "[redacted]"}
    ],
    "card": "[card]",
    "paid": true
  }
}
```

The masks find what looks like such a value, and cannot know every secret: a password in a
field of its own looks like any other text. Name such places in `POSTFLY_AI_REDACT_PATHS`, or
leave the values out.

What a destination answered is always masked, and cut at 1 KB.

### What a model does with it

A model reads what it is given, and a webhook can have words that try to tell it what to do. The
message says that the data is no instruction, and Postfly never does by itself what a model
answered: a person looks at it first.

## Limits and costs

Each request to the model is one of the provider, which it charges by its tokens.

- A feature asks the model at most 20 times a minute at an instance.
- `POSTFLY_AI_DAILY_REQUEST_LIMIT` is how many requests may go in a day of UTC, at all instances
  together: 500 unless you set it. Then the features say that the daily limit is reached, until
  the day is over.
- An answer that is no JSON, or not the JSON that the feature asked for, is asked for once more,
  with the same words, and that is a second request. Filter rules that a connection could not
  have are asked for once more too, with what was wrong. A question has two requests at most.
- A test of the connection is a few dozen tokens. A suggestion of filter rules is a few thousand,
  most of them the paths of the bodies, and so is an explanation of a failure, most of them the
  attempts. An explanation that is kept costs nothing.

Set a limit of spending at the provider too. Postfly counts requests, and the provider counts
what they cost.

Every question to the model is noted in [the audit log](api.md#the-audit-log) as `ai.request`,
by whoever asked it: the feature, the model, how long it took, how many requests went and how
many tokens they had, and never what was sent or answered. The metrics count the questions and
how long they took ([Metrics](configuration.md#metrics)).
