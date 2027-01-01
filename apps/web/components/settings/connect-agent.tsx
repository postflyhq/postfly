"use client"

import { useId, useState } from "react"

import { Field, FieldLabel } from "@workspace/ui/components/field"
import { Skeleton } from "@workspace/ui/components/skeleton"

import { Choose } from "@/components/choose"
import { CodeBlock } from "@/components/code-block"
import { Problem } from "@/components/problem"
import { Warning } from "@/components/warning"
import { CreateKey } from "@/components/settings/create-key"
import { $api } from "@/lib/api/query"
import { CLIENTS, clientOf, DEFAULT_CLIENT, KEY_VARIABLE, mcpUrl } from "@/lib/settings/agents"
import { headerOf } from "@/lib/settings/keys"

const CHOICES = CLIENTS.map(({ value, label }) => ({ value, label }))

/**
 * Where the MCP server of this instance is, the button that creates a key for an agent, and how
 * each client that the guide names is told about the server. An instance that was started
 * without the server says so instead.
 */
export function ConnectAgent() {
  const id = useId()
  const instance = $api.useQuery("get", "/api/instance")
  const [chosen, setChosen] = useState(DEFAULT_CLIENT)
  const facts = instance.data

  if (facts === undefined) {
    return instance.isError ? (
      <Problem error={instance.error} onRetry={() => void instance.refetch()} />
    ) : (
      <div role="status" aria-label="Loading the MCP server" className="grid gap-3">
        <Skeleton className="h-9 w-full" />
        <Skeleton className="h-9 w-48" />
        <Skeleton className="h-24 w-full" />
      </div>
    )
  }
  if (!facts.mcpEnabled) {
    return (
      <Warning>
        This instance has no MCP server: it was started with{" "}
        <code className="font-mono text-xs">POSTFLY_MCP_ENABLED=false</code>. Without the setting,
        it serves one at <code className="font-mono text-xs">/mcp</code>.
      </Warning>
    )
  }
  const url = mcpUrl(facts.publicUrl)
  const client = clientOf(chosen)

  return (
    <div className="grid gap-6">
      <div className="grid gap-2">
        <p className="text-sm font-medium">The address of the MCP server</p>
        <CodeBlock label="The address of the MCP server" what="the address" text={url} wrapped />
      </div>
      <div className="grid gap-2">
        <p className="text-sm text-muted-foreground">
          An agent gets in with a key of its own. Keep it where the agent runs, as{" "}
          <code className="font-mono text-xs">{KEY_VARIABLE}</code>.
        </p>
        <div>
          <CreateKey forAnAgent />
        </div>
      </div>
      <div className="grid gap-3">
        <Field>
          <FieldLabel htmlFor={`${id}-client`}>Your agent</FieldLabel>
          <Choose id={`${id}-client`} choices={CHOICES} value={chosen} onChange={setChosen} />
        </Field>
        <p className="text-sm text-muted-foreground">{client.where}</p>
        <CodeBlock
          label={`How ${client.label} connects`}
          what="the example"
          text={client.example(url)}
        />
        <p className="text-sm text-muted-foreground">
          Another client of MCP that speaks Streamable HTTP takes the address, and the key in the
          header <code className="font-mono text-xs">{headerOf("<key>")}</code>.
        </p>
      </div>
    </div>
  )
}
