import { quoted } from "../sources/example"
import type { Access } from "./keys"

/**
 * The address of the MCP server of an instance.
 *
 * @param publicUrl the address of Postfly as the API says it, without a slash at its end
 */
export function mcpUrl(publicUrl: string): string {
  return `${publicUrl}/mcp`
}

/** The variable that the examples read the key of the agent from, where the agent runs. */
export const KEY_VARIABLE = "POSTFLY_API_KEY"

/**
 * What a key for an agent may do, in the words of its tools. The values are those of `ACCESS`,
 * so `scopesOf` gives their scopes, and the first one only reads, as a new key does.
 */
export const AGENT_ACCESS: readonly Access[] = [
  {
    value: "read",
    label: "Read only",
    description: "It finds webhooks and reads what their deliveries came to, and changes nothing.",
    scopes: ["read"],
  },
  {
    value: "write",
    label: "Read and write",
    description: "It can also retry, replay, pause and create. No tool deletes anything.",
    scopes: ["read", "write"],
  },
]

/** A client of MCP, and how it is told where Postfly is, as the guide to the agents says. */
export interface AgentClient {
  value: string
  label: string
  /** Where the example goes, as a sentence that ends with a colon. */
  where: string
  /** What tells the client about the MCP server at this address. */
  example: (url: string) => string
}

const CLAUDE_CODE: AgentClient = {
  value: "claude-code",
  label: "Claude Code",
  where: "In a terminal, in the folder of the project:",
  example: (url) =>
    `claude mcp add --transport http postfly ${quoted(url)} \\\n` +
    `  --header "Authorization: Bearer $${KEY_VARIABLE}"`,
}

/** The clients that the guide names, each as its own documentation says to add a server. */
export const CLIENTS: readonly AgentClient[] = [
  CLAUDE_CODE,
  {
    value: "codex",
    label: "Codex",
    where: "In ~/.codex/config.toml:",
    example: (url) =>
      // A string of TOML is written as one of JSON, for what these can have in them.
      `[mcp_servers.postfly]\nurl = ${JSON.stringify(url)}\n` +
      `bearer_token_env_var = "${KEY_VARIABLE}"`,
  },
  {
    value: "vs-code",
    label: "VS Code",
    where: "In ~/.copilot/mcp-config.json, or in .mcp.json at the root of a workspace:",
    example: (url) =>
      jsonOf({ type: "http", url, headers: { Authorization: `Bearer \${${KEY_VARIABLE}}` } }),
  },
  {
    value: "cursor",
    label: "Cursor",
    where: "In ~/.cursor/mcp.json, or in .cursor/mcp.json in a project:",
    example: (url) => jsonOf({ url, headers: { Authorization: `Bearer \${env:${KEY_VARIABLE}}` } }),
  },
]

/** The client that the page shows first. */
export const DEFAULT_CLIENT = CLAUDE_CODE.value

/** The client of a choice of the page. A value that is no choice gives the first one. */
export function clientOf(value: string): AgentClient {
  return CLIENTS.find((client) => client.value === value) ?? CLAUDE_CODE
}

/**
 * The file of a client that names its servers in `mcpServers`, with Postfly in it. The headers
 * are on one line, as the guide has them.
 */
function jsonOf(server: { type?: string; url: string; headers: Record<string, string> }) {
  const { headers, ...rest } = server
  const lines = Object.entries(rest).map(
    ([name, value]) => `      "${name}": ${JSON.stringify(value)},`
  )
  const header = Object.entries(headers)
    .map(([name, value]) => `"${name}": ${JSON.stringify(value)}`)
    .join(", ")
  return [
    "{",
    '  "mcpServers": {',
    '    "postfly": {',
    ...lines,
    `      "headers": { ${header} }`,
    "    }",
    "  }",
    "}",
  ].join("\n")
}
