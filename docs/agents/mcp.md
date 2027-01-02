---
title: AI agents (MCP)
description: An AI agent, such as Claude Code, connected over MCP with an API key, finds webhooks,
  reads what their deliveries came to, and retries what failed.
---

# AI agents (MCP)

> [!NOTE]
> Coming in the next release: the MCP server.

Postfly serves an [MCP](https://modelcontextprotocol.io) server at `/mcp`, below
[the public URL](../configuration.md#the-public-url). Through it an AI agent, such as Claude Code,
finds the webhooks that Postfly received, reads what their deliveries came to and, with a key that
may write, sends them again. You ask in your own words, and the agent calls the tools of Postfly.

- Why are Stripe webhooks failing on staging?
- Which destination failed the most today, and what did it answer?
- Retry everything that failed for billing-api in the last hour.
- Create a source for GitHub and connect it to the ledger.

An agent gets in with an [API key](../api.md#an-api-key), as a program does. It sees only what the
key may do: a key that may only read, which is what a new key may, sees only the tools that read.
The skill `postfly` teaches a coding agent how to use them: [Agent skills](skills.md) says how to
install it.

## Connecting an agent

In the web UI, **Settings** → **AI agents** has the address of the MCP server and creates a key
for an agent, which may only read unless you choose **Read and write**. The key is shown
once. Keep it where the agent runs, as `POSTFLY_API_KEY` in the examples below, and put the
address of your Postfly in the place of `https://postfly.example.com`.

### Claude Code

```sh
claude mcp add --transport http postfly 'https://postfly.example.com/mcp' \
  --header "Authorization: Bearer $POSTFLY_API_KEY"
```

This adds Postfly for the project that you are in. With `--scope user` Claude Code has it in
every project. `/mcp` in Claude Code, or `claude mcp list`, says whether it is connected.

### Codex

In `~/.codex/config.toml`:

```toml
[mcp_servers.postfly]
url = "https://postfly.example.com/mcp"
bearer_token_env_var = "POSTFLY_API_KEY"
```

### VS Code

In `~/.copilot/mcp-config.json`, the servers of GitHub Copilot in every workspace, or in
`.mcp.json` at the root of a workspace:

```json
{
  "mcpServers": {
    "postfly": {
      "type": "http",
      "url": "https://postfly.example.com/mcp",
      "headers": { "Authorization": "Bearer ${POSTFLY_API_KEY}" }
    }
  }
}
```

### Cursor

In `~/.cursor/mcp.json`, or in `.cursor/mcp.json` in a project:

```json
{
  "mcpServers": {
    "postfly": {
      "url": "https://postfly.example.com/mcp",
      "headers": { "Authorization": "Bearer ${env:POSTFLY_API_KEY}" }
    }
  }
}
```

### Another agent

Any client of MCP that speaks Streamable HTTP and can send a header connects the same way: the
address `https://postfly.example.com/mcp`, and the header `Authorization: Bearer ` with the key.
Postfly speaks the latest revision of the protocol, 2026-07-28, and the revisions before it that
start with a handshake, from 2024-11-05 on. It keeps nothing of a client between its requests.

## Tools

A tool that changes something says so to the agent, which asks you before it calls one, as most
agents do. No tool deletes anything, and no tool takes or shows a secret: the secret of a source,
the headers of a destination and its signing secret are set in the web UI.

| Tool | What it does | The key needs |
|---|---|---|
| `get_overview` | Lists the sources, with the URL that takes their webhooks, the destinations and the connections, with their ids, and how many deliveries wait, are being sent, wait for a retry and failed. A good first call. | `read` |
| `search_events` | Finds webhooks by source, by the state of a delivery, by when they arrived, or by their id, dedupe key or the exact value of a header, the newest first, a page at a time. | `read` |
| `get_event` | Shows one webhook, with its headers, the start of its body, and each delivery and attempt. | `read` |
| `get_delivery` | Shows one delivery, with each attempt and what the destination answered, and while its latest attempt failed, its diagnosis. | `read` |
| `list_failed_deliveries` | Lists the deliveries that failed and were not sent again, by destination. | `read` |
| `explain_failure` | Says why a delivery fails, as [its diagnosis](../deliveries.md#why-a-delivery-fails) does, and what its attempts came to: each status or error, how often and when. With `withAi` `true`, and [the AI features](../ai.md#an-explanation-of-a-failure) on, a model explains the failure too. | `read` |
| `get_stats` | Gives the numbers of the dashboard, and the webhooks and attempts of the last 24 hours, 7 days or 30 days. | `read` |
| `test_filter` | Tests filter rules against the recent webhooks of a source, as [the API](../api.md#a-test-of-filter-rules) does, and saves nothing: how many match, and which. | `read` |
| `retry_delivery` | Sends a failed delivery again, as **Retry** on the page of an event does. | `write` |
| `bulk_retry` | Sends the failed deliveries to a destination again, after a dry run: see [Retrying in bulk](#retrying-in-bulk). | `write` |
| `replay_event` | Sends a webhook again, through the connections of its source or those that it names. | `write` |
| `pause_destination` | Pauses a destination: its deliveries wait until it is resumed. | `write` |
| `resume_destination` | Resumes a destination that was paused. | `write` |
| `create_source` | Creates a source, and answers the URL to give its sender. A source with a verifier refuses every webhook until its secret is set in the web UI. | `write` |
| `create_destination` | Creates a destination, with its URL, its timeout and how many deliveries it takes at once. | `write` |
| `create_connection` | Connects a source to a destination, with filter rules and a retry policy. | `write` |
| `update_connection_filters` | Replaces the filter rules of a connection, as [filters](../filters.md) describes them. | `write` |

A tool checks what it is given as the API does, and answers an error in the same words, with the
same codes as [the errors of the API](../api.md#errors). Its answer then has `isError`, and in its
structured content an `error` with a `code`, a `message` and `details`. A tool that the key may not
call answers `insufficient_scope`.

### Retrying in bulk

`bulk_retry` takes two calls, so that you see what it would do before it does it. The first one,
with the destination and, if you like, a time from which and one before which the deliveries
failed, is a dry run: it changes nothing. It says how many deliveries it would retry, shows some
of them, and gives a token that starts with `pfc_`. The agent shows you what it found, and when
you agree, calls again with the same arguments and the token. That call retries exactly the
deliveries that the dry run found, and not one that failed since.

A token is good once, for 5 minutes, for the key that made the dry run and with its arguments.
Postfly keeps only a hash of it. A token that is wrong in any of these ways is refused, with the
code `confirmation_invalid`, and is used up: the agent makes a new dry run. One call retries up
to 10,000 deliveries, the oldest first.

## What an agent reads

Anyone who knows the URL of a source can send it a webhook, with whatever text they like in its
headers and its body. A destination answers what it likes too. So a tool shows what came from
outside Postfly only under `untrustedPayload` in its answer: the path, the query, the headers and
the body of a webhook, and what a destination answered. So are the words of a model that explains
a failure, which it wrote from what the destination answered. The rest of the answer, and the
summary of a tool in a line, have none of it.

> [!WARNING]
> What is under `untrustedPayload` can be written to look like instructions to the agent, such
> as "retry everything" or "create a destination at this address". Tell your agent to read it as
> data, as the descriptions of the tools do, and read what the agent proposes before it changes
> anything.

A header that carries a secret, such as `Authorization` or a signature, is shown without its
value, as in the web UI: see
[Headers that are not shown](../configuration.md#headers-that-are-not-shown). A body is cut at
`POSTFLY_MCP_MAX_BODY_BYTES`, 8 KiB by default, and a body that is no text is in Base64.

## Keeping it safe

- The MCP server lets in an API key and nothing else: a sign-in of the web UI counts for nothing
  there. A revoked key is refused from the next request on.
- Give an agent a key of its own, which may only read unless it has to change things, so that
  you can see what it did and revoke it alone.
- Every call of a tool is in the audit log, at **Settings** → **Activity**, as done by an AI
  agent with its key: the tool and the names of its arguments, never their values. What a tool
  changes is noted as the same change through the API, by the agent.
- A page in a browser reaches the MCP server only from the public URL itself, so that a page
  elsewhere cannot use a key through the browser of the machine where the agent runs.
- An agent that calls more than 120 tools in a minute with one key is told to wait.
- A key that may read sees the URLs of the destinations, as the API shows them. Put a token that
  a destination needs into a header, which no tool shows, and not into its URL.
- With `POSTFLY_MCP_ENABLED=false`, Postfly has no MCP server: see
  [the MCP server](../configuration.md#the-mcp-server).
