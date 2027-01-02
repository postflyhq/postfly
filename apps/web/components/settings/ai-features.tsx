"use client"

import { Skeleton } from "@workspace/ui/components/skeleton"

import { CodeBlock } from "@/components/code-block"
import { GuideLink } from "@/components/guide-link"
import { Problem } from "@/components/problem"
import { TestAi } from "@/components/settings/test-ai"
import { $api } from "@/lib/api/query"
import type { components } from "@/lib/api/schema"
import { AI_GUIDE } from "@/lib/navigation"
import {
  bodyWords,
  NEVER_SENT,
  OLLAMA_COMMANDS,
  OLLAMA_OVERRIDE,
  OLLAMA_SETTINGS,
  PROVIDER_NAMES,
  usageOf,
} from "@/lib/settings/ai"

type AiStatus = components["schemas"]["AiStatusView"]

/** One fact about the AI features: what it is called, and what it is. */
function Fact({ name, children }: { name: string; children: React.ReactNode }) {
  return (
    // At the top of its cell, also beside a taller fact.
    <div className="grid min-w-0 content-start gap-1">
      <dt className="text-muted-foreground">{name}</dt>
      <dd className="min-w-0">{children}</dd>
    </div>
  )
}

/** A text of a setting, cut off at a width that fits a phone. */
function Setting({ text }: { text: string }) {
  return (
    <code className="block max-w-60 truncate font-mono text-xs sm:max-w-md" title={text}>
      {text}
    </code>
  )
}

/** How to turn the AI features on, with a model on the server of Postfly: Ollama. */
function TurnOn() {
  const code = "font-mono text-xs"
  return (
    <div className="grid gap-4 text-sm">
      <p>
        The AI features are off, and Postfly asks no model. To turn them on with a model on your own
        server, run Ollama in the Compose project of Postfly. Put this in{" "}
        <code className={code}>compose.override.yml</code> next to{" "}
        <code className={code}>compose.yml</code>:
      </p>
      <CodeBlock label="compose.override.yml" what="the file" text={OLLAMA_OVERRIDE} />
      <p>
        Then point Postfly at it in <code className={code}>.env</code>. Ollama takes no key:
      </p>
      <CodeBlock label="The settings in .env" what="the settings" text={OLLAMA_SETTINGS} />
      <p>Start both, and download the model into the volume of Ollama, about 1 GB:</p>
      <CodeBlock label="The commands" what="the commands" text={OLLAMA_COMMANDS} />
      <p className="text-muted-foreground">
        OpenAI, Anthropic and OpenRouter take a key of yours instead. See{" "}
        <GuideLink href={AI_GUIDE}>how to turn them on</GuideLink>.
      </p>
    </div>
  )
}

/** The settings that the AI features run with, and what goes of a webhook by them. */
function Status({ status }: { status: AiStatus }) {
  return (
    <div className="grid gap-6">
      <dl className="grid gap-x-6 gap-y-3 rounded-lg border p-4 text-sm sm:grid-cols-2">
        <Fact name="Provider">
          {status.provider === null ? "None" : PROVIDER_NAMES[status.provider]}
          {status.baseUrlHost === null ? null : (
            <p className="mt-1 text-xs text-muted-foreground">
              At <code className="font-mono">{status.baseUrlHost}</code>
            </p>
          )}
        </Fact>
        <Fact name="Model">{status.model === null ? "None" : <Setting text={status.model} />}</Fact>
        <Fact name="Requests today">
          <span className="tabular-nums">{usageOf(status)}</span>
          <p className="mt-1 text-xs text-muted-foreground">
            In the day of UTC, at all instances together.
          </p>
        </Fact>
        <Fact name="What goes of a webhook">
          <p>{bodyWords(status)}</p>
          {status.includeValues && status.redactPaths && status.redactPaths.length > 0 ? (
            <div className="mt-2 grid gap-1">
              <p className="text-xs text-muted-foreground">Never the values at:</p>
              <ul className="grid gap-1">
                {status.redactPaths.map((path) => (
                  <li key={path}>
                    <Setting text={path} />
                  </li>
                ))}
              </ul>
            </div>
          ) : null}
          <p className="mt-2 text-xs text-muted-foreground">{NEVER_SENT}</p>
        </Fact>
      </dl>
      <TestAi />
    </div>
  )
}

/**
 * Whether the AI features are on, with which provider and model, how many requests went today,
 * and what goes of a webhook, with a test of the connection. While they are off, it says how to
 * turn them on.
 */
export function AiFeatures() {
  const query = $api.useQuery("get", "/api/ai/status")
  const status = query.data

  if (status === undefined) {
    return query.isError ? (
      <Problem error={query.error} onRetry={() => void query.refetch()} />
    ) : (
      <div role="status" aria-label="Loading the AI features" className="grid gap-3">
        <Skeleton className="h-6 w-1/3" />
        <Skeleton className="h-6 w-1/2" />
        <Skeleton className="h-24 w-full" />
      </div>
    )
  }
  return status.enabled ? <Status status={status} /> : <TurnOn />
}
