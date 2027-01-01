import { readFileSync } from "node:fs"

import { describe, expect, test } from "vitest"

import { AGENT_ACCESS, CLIENTS, clientOf, DEFAULT_CLIENT, KEY_VARIABLE, mcpUrl } from "./agents"
import { ACCESS, DEFAULT_ACCESS, scopesOf } from "./keys"

const GUIDE = readFileSync(new URL("../../../../docs/agents/mcp.md", import.meta.url), "utf8")
const EXAMPLE_URL = "https://postfly.example.com/mcp"

/** The code blocks of the guide, each without its fences. */
const BLOCKS = [...GUIDE.matchAll(/^```\w*\n([\s\S]*?)\n```$/gm)].map(([, block]) => block)

describe("the MCP server", () => {
  test("is at /mcp below the public URL", () => {
    expect(mcpUrl("https://postfly.example.com")).toBe(EXAMPLE_URL)
  })
})

describe("the examples of the clients", () => {
  test.each(CLIENTS)("are those of the guide: $label", (client) => {
    expect(GUIDE).toContain(`\n### ${client.label}\n`)
    expect(BLOCKS).toContain(client.example(EXAMPLE_URL))
  })

  test("start with Claude Code, which a choice that is none gives too", () => {
    expect(CLIENTS[0]!.value).toBe(DEFAULT_CLIENT)
    expect(clientOf("codex").label).toBe("Codex")
    expect(clientOf("nothing").value).toBe(DEFAULT_CLIENT)
  })

  test("read the key from the environment, and never have one", () => {
    for (const client of CLIENTS) {
      expect(client.example(EXAMPLE_URL)).toContain(KEY_VARIABLE)
      expect(client.example(EXAMPLE_URL)).not.toContain("pf_")
    }
  })

  test("keep an address as one word of the shell, and as a string of JSON", () => {
    const odd = mcpUrl(`https://postfly.example.com/a'b"c`)
    const [claude, codex, ...files] = CLIENTS

    expect(claude!.example(odd)).toContain(`'https://postfly.example.com/a'\\''b"c/mcp'`)
    expect(codex!.example(odd)).toContain(`url = "https://postfly.example.com/a'b\\"c/mcp"`)
    for (const file of files) {
      expect(JSON.parse(file.example(odd)).mcpServers.postfly.url).toBe(odd)
    }
  })

  test("that are files of JSON name Postfly in mcpServers, with the header of the key", () => {
    const [, , vsCode, cursor] = CLIENTS

    expect(JSON.parse(vsCode!.example(EXAMPLE_URL))).toEqual({
      mcpServers: {
        postfly: {
          type: "http",
          url: EXAMPLE_URL,
          headers: { Authorization: "Bearer ${POSTFLY_API_KEY}" },
        },
      },
    })
    expect(JSON.parse(cursor!.example(EXAMPLE_URL))).toEqual({
      mcpServers: {
        postfly: { url: EXAMPLE_URL, headers: { Authorization: "Bearer ${env:POSTFLY_API_KEY}" } },
      },
    })
  })
})

describe("what a key for an agent may do", () => {
  test("is what a key may do, in the words of the tools", () => {
    expect(AGENT_ACCESS.map((access) => access.value)).toEqual(ACCESS.map((each) => each.value))
    for (const access of AGENT_ACCESS) {
      expect(scopesOf(access.value)).toEqual(access.scopes)
    }
  })

  test("is to read only, unless somebody chooses more", () => {
    expect(AGENT_ACCESS[0]!.value).toBe(DEFAULT_ACCESS)
    expect(AGENT_ACCESS[0]!.scopes).toEqual(["read"])
  })
})
