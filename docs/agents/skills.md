---
title: Agent skills
description: The skills that teach a coding agent to work with Postfly or to add a provider to
  it, and how to install them.
---

# Agent skills

> [!NOTE]
> Coming in the next release: the skills of this guide.

A skill is a folder of instructions that a coding agent reads when a task needs them, in the
open format of [Agent Skills](https://agentskills.io). Postfly has two, in the folder
[`skills`](https://github.com/postflyhq/postfly/tree/main/skills) of its repository:

| Skill | For | What it teaches an agent |
|---|---|---|
| `postfly` | Those who use Postfly | Connecting to Postfly through the [MCP server](mcp.md) or the [API](../api.md), setting up a provider, writing the endpoint that receives deliveries, and finding out why webhooks fail. |
| `add-postfly-provider` | Those who contribute to Postfly | Adding a verifier for another provider, from its name and the URL of its webhook documentation, as [Adding a verifier](../adding-a-verifier.md) says. |

## Installing a skill

### With the skills CLI

The [skills CLI](https://github.com/vercel-labs/skills) installs a skill of the repository for
the agents that you name. It needs Node.js 22.20 or later:

```sh
npx skills add postflyhq/postfly --skill postfly
```

- `-a` names the agent, such as `-a claude-code`, `-a codex` or `-a cursor`. Without it, the
  CLI asks.
- `-g` installs the skill for your user, in every project. Without it, the skill goes into the
  project, where your team gets it with a commit.
- `npx skills add postflyhq/postfly --list` lists the skills of the repository.

The skill for contributors is installed the same way, with `--skill add-postfly-provider`.

### By hand

A skill is its folder. Copy the folder where your agent reads skills:

| Agent | For a project | For your user |
|---|---|---|
| Claude Code | `.claude/skills/` | `~/.claude/skills/` |
| Codex | `.agents/skills/` | `~/.agents/skills/` |
| VS Code, with GitHub Copilot | `.github/skills/` | `~/.copilot/skills/` |
| Cursor | `.cursor/skills/` or `.agents/skills/` | `~/.cursor/skills/` or `~/.agents/skills/` |

For Claude Code and your user, for example:

```sh
git clone --depth 1 https://github.com/postflyhq/postfly.git postfly-skills
mkdir -p ~/.claude/skills
cp -R postfly-skills/skills/postfly ~/.claude/skills/
```

Codex also installs skills with its own skill `$skill-installer`: ask it to install the skill
`postfly` from the repository `postflyhq/postfly`.

In a checkout of Postfly, the skill for contributors is there already: name
`skills/add-postfly-provider/SKILL.md` to your agent, or copy the folder where it reads the
skills of a project.

## Using the skills

An agent reads the description of every skill, and a whole skill when a task fits it: "Set up
a Postfly source for the webhooks of our GitHub repository", "Write the endpoint that receives
Postfly's deliveries in our Express app", "Why are Stripe webhooks failing on staging?". You
can also name a skill, such as `/postfly` in Claude Code.

- **The skill `postfly` works best with the MCP server connected**, with a key that may only
  read until the agent has to change something. It asks before every change, and never asks
  for a key or a secret in the conversation: the key is in the environment of the agent, and
  the secrets are entered in the web UI of Postfly.
- **Its receivers are tested.** The files in
  [`skills/postfly/examples`](https://github.com/postflyhq/postfly/tree/main/skills/postfly/examples)
  check `Postfly-Signature` and handle each `Idempotency-Key` once, in TypeScript, Python, Java
  and Go, with nothing but the standard library of each. CI runs each of them against requests
  that Postfly's own code signs. [Deliveries](../deliveries.md#handling-a-delivery-once) says
  what they rest on. Two more, in TypeScript and Python, hand each delivery to an AI agent and
  acknowledge it when the agent is done, as
  [Trigger an AI agent from GitHub reliably](github.md#the-receiver) shows. CI runs them
  against a Postfly.
- **With the skill `add-postfly-provider`, you are the author of the pull request.** Read and
  check everything that the agent wrote before you send it, above all the facts that it took
  from the documentation of the provider and where the signature of its fixture comes from.
