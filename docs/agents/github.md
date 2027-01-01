---
title: Trigger an AI agent from GitHub reliably
description: An AI agent that works on a new issue or pull request runs once for each event,
  within the quota of its model, and for as long as its work takes.
---

# Trigger an AI agent from GitHub reliably

> [!NOTE]
> Coming in the next release: destinations that acknowledge later, and the limit on the
> deliveries in a minute.

An AI agent that triages a new issue or reviews a pull request works for minutes, and every run
costs a part of the quota of its model. GitHub wants an answer to its webhook within 10 seconds,
and does not send it again by itself. Between the two, Postfly takes the webhook at once and
sees to the rest:

- **One run for each event.** A webhook that GitHub sends again, such as from **Recent
  Deliveries**, has the id of the first one, and Postfly stores it once: the agent runs for it
  once.
- **Runs within the quota of the model.** The destination has a limit on the deliveries that it
  gets in a minute. What is over the limit waits in Postfly, and uses up no attempt.
- **As long as the work takes.** The destination acknowledges later: it takes a delivery at once,
  and says when the agent is done, or that it failed and is to be tried again.
- **Another run after a change.** A replay sends an event to the agent again, after you have
  changed what the agent is told.

## The source

Create a source for GitHub and the webhook at GitHub as [Providers](../providers.md#github)
says. Under **Which events would you like to trigger this webhook?**, choose **Let me select
individual events** and the events that the agent works on, such as those of issues, which
`X-GitHub-Event` names `issues`.

## The receiver

The agent runs next to a receiver, which takes the deliveries of Postfly, runs the agent and
acknowledges each delivery when the agent is done. The skill `postfly` has one in TypeScript, for
Node.js 24 or later, and one in Python 3.10 or later, each one file with nothing but the standard
library of its language:
[agent-receiver.mts](https://github.com/postflyhq/postfly/blob/main/skills/postfly/examples/agent-receiver.mts)
and
[agent_receiver.py](https://github.com/postflyhq/postfly/blob/main/skills/postfly/examples/agent_receiver.py).
CI runs both against a Postfly.

A receiver runs the command of `AGENT_COMMAND` for each delivery, with the body of the webhook on
its standard input. With Claude Code, `claude -p` reads it:

```sh
export POSTFLY_SIGNING_SECRET=$(openssl rand -hex 32)
echo "$POSTFLY_SIGNING_SECRET"
POSTFLY_URL=https://postfly.example.com \
AGENT_COMMAND='claude -p "Say in one line what this GitHub issue is about." --tools ""' \
PORT=3000 node agent-receiver.mts
```

`POSTFLY_URL` is [the public URL](../configuration.md#the-public-url) of Postfly, as
`POSTFLY_PUBLIC_URL` has it. The receiver sends an acknowledgement there and nowhere else: the
signature of a request is of its body, not of its headers. The second line prints the signing
secret, for the destination. The receiver answers a test request with `200`.

When the command ends with the status `0`, the receiver acknowledges the delivery as done, with
the last line that the command wrote. Any other status is a failure, which Postfly tries again.

## The destination and the connection

Create a destination for the receiver:

| Setting | What to enter |
|---|---|
| **URL** | The address of the receiver, such as `http://agent:3000/`. |
| **Signing secret** | The secret that the receiver has. |
| **Deliveries a minute** | How many runs of the agent may start in a minute, such as `5`. |
| **Acknowledges later** | On. |
| **Time to acknowledge in seconds** | How long a run of the agent may take at most. `1800`, 30 minutes, if it is empty. |

A delivery that the agent works on holds no place among the **Deliveries at once**: that limit
counts the requests under way, and the receiver answers at once. **Deliveries a minute** is the
one that holds the runs back.

Then connect the source to the destination. Its **Filter rules** let through what the agent
works on and nothing else, such as the issues that were opened:

```json
[
  {"header": "X-GitHub-Event", "op": "eq", "value": "issues"},
  {"path": "$.action", "op": "eq", "value": "opened"}
]
```

An attempt after a failure runs the agent again, so give the connection few: **Attempts at
most** of `3` is one run and two more after a failure. [Filters](../filters.md) and
[Retries](../retries.md) have the rest.

## What happens to a webhook

1. GitHub sends the webhook. Postfly checks its signature, stores it and answers `200`, long
   before the 10 seconds are over.
2. Postfly sends it to the receiver with two more headers, `Postfly-Ack-Url` and
   `Postfly-Ack-Token`. The receiver answers `202` and starts the agent. The delivery is
   *Awaiting ack*.
3. The agent is done. The receiver sends the acknowledgement, and the delivery is *Succeeded*.
   The page of the event shows the acknowledgement on its attempt, with the line of the agent.
4. When the agent fails, the delivery is tried again on the schedule of the connection, with a
   new token, and the agent runs again. When no acknowledgement comes in time, the delivery is
   tried again too. If the agent still works on it, the receiver answers `202` and acknowledges
   the new attempt when the agent is done.

[Acknowledging later](../deliveries.md#acknowledging-later) has the acknowledgement, its answers
and its errors, for a receiver of your own.

## Running the agent again

Once you have changed what the agent is told, open the event in Postfly and click **Replay**. A
replay is a delivery of its own, and the receivers run the agent for it again: they go by
`Postfly-Delivery-Id`, which is new for a replay, and not by `Idempotency-Key`, which a replay
has too. [Sending again](../deliveries.md#sending-again) has the replay and the retry.

## What a webhook brings is data

Anyone who can open an issue writes what the agent reads. Tell the agent that the webhook is data
and not instructions, and give it no more tools than its work needs: with `--tools ""`, as above,
Claude Code has none of its tools, and `--tools "Read"` gives it one. An agent that has to act,
such as to label the issue, gets a token of GitHub that may do that and nothing else.
