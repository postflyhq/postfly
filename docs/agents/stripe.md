---
title: Trigger an AI agent from Stripe
description: An AI agent that works on a dispute or a payment that failed runs once for each
  event, within the quota of its model, and for as long as its work takes.
---

# Trigger an AI agent from Stripe

> [!NOTE]
> Coming in the next release: destinations that acknowledge later, and the limit on the
> deliveries in a minute.

Stripe wants a `2xx` answer quickly, before any work that could take long, and an AI agent that
looks into a dispute works for minutes. When Stripe gets no `2xx`, it sends the event again, in
live mode for up to three days, and in a sandbox three times over a few hours. Postfly answers
Stripe at once and sees to the rest:

- **One run for each event.** Every attempt of Stripe's has the `id` of its event, and Postfly
  stores the event once: the agent runs for it once.
- **Runs within the quota of the model.** The destination has a limit on the deliveries that it
  gets in a minute. When many events come at once, such as the payments of many invoices that
  fail on one day, what is over the limit waits in Postfly, and uses up no attempt.
- **As long as the work takes.** The destination acknowledges later: it takes a delivery at once,
  and says when the agent is done, or that it failed and is to be tried again.
- **Another run after a change.** A replay sends an event to the agent again, after you have
  changed what the agent is told.

## The source

Create a source for Stripe and the endpoint at Stripe as [Providers](../providers.md#stripe)
says. At Stripe, choose the events that the agent works on, such as `charge.dispute.created`,
which Stripe sends when a customer disputes a charge with their bank, and
`invoice.payment_failed`, when a payment of an invoice fails.

## The receiver

The receiver takes the deliveries of Postfly, runs the agent with the body of the event on its
standard input, and acknowledges each delivery when the agent is done. It is the one of
[the guide for GitHub](github.md#the-receiver), in TypeScript or in Python, with what the agent is
told about Stripe:

```sh
POSTFLY_SIGNING_SECRET=<the signing secret of the destination> \
POSTFLY_URL=https://postfly.example.com \
AGENT_COMMAND='claude -p "Say in one line what this Stripe event asks of us." --tools ""' \
PORT=3000 node agent-receiver.mts
```

## The destination and the connection

Create a destination for the receiver, with the settings of
[the guide for GitHub](github.md#the-destination-and-the-connection): its **URL**, the **Signing
secret** of the receiver, **Acknowledges later** on, a **Time to acknowledge in seconds** that
fits a run of the agent, and **Deliveries a minute**, which holds the runs back.

Then connect the source to the destination. Its **Filter rules** let through what the agent
works on and nothing else:

```json
[{"path": "$.type", "op": "in", "value": ["charge.dispute.created", "invoice.payment_failed"]}]
```

An attempt after a failure runs the agent again, so give the connection few: **Attempts at
most** of `3` is one run and two more after a failure.

## What happens to an event

1. Stripe sends the event. Postfly checks its signature, stores it and answers `200` at once.
2. Postfly sends it to the receiver, which answers `202` and starts the agent. The delivery is
   *Awaiting ack*.
3. The agent is done. The receiver sends the acknowledgement, and the delivery is *Succeeded*.
   The page of the event shows the acknowledgement on its attempt, with the line of the agent.
4. When the agent fails, or no acknowledgement comes in time, the delivery is tried again on the
   schedule of the connection.

[Acknowledging later](../deliveries.md#acknowledging-later) has the acknowledgement, its answers
and its errors, for a receiver of your own.

## Events out of order

Stripe does not promise to send the events in the order in which they happened: an event can
come after a later one about the same object. So an agent that acts on an object reads it from
Stripe first, as it is now, and does not go by the object in the event alone. It gets a secret
key of Stripe with limited permissions, one that starts with `rk_`, which reads what the agent
needs and writes nothing that it does not have to.

## Running the agent again

Once you have changed what the agent is told, open the event in Postfly and click **Replay**. A
replay is a delivery of its own, and the receiver runs the agent for it again.
[Sending again](../deliveries.md#sending-again) has the replay and the retry.

## What an event brings is data

Some of what the agent reads came from your customers, such as the names and the addresses that
they entered. Tell the agent that the event is data and not instructions, and give it no
more tools than its work needs: with `--tools ""`, as above, Claude Code has none of its tools.
