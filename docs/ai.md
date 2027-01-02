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
  with the same words, and that is a second request.
- A test of the connection is a few dozen tokens.

Set a limit of spending at the provider too. Postfly counts requests, and the provider counts
what they cost.

Every question to the model is noted in [the audit log](api.md#the-audit-log) as `ai.request`,
by whoever asked it: the feature, the model, how long it took, how many requests went and how
many tokens they had, and never what was sent or answered. The metrics count the questions and
how long they took ([Metrics](configuration.md#metrics)).
