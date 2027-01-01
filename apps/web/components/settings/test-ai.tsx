"use client"

import { useQueryClient } from "@tanstack/react-query"
import { Loader2Icon, SparklesIcon } from "lucide-react"

import { Button } from "@workspace/ui/components/button"

import { messageOf } from "@/lib/api/errors"
import { $api } from "@/lib/api/query"
import type { components } from "@/lib/api/schema"
import { formatDuration } from "@/lib/format"
import { requestsOf, tokensOf } from "@/lib/settings/ai"

type AiTest = components["schemas"]["AiTestView"]

/** A text as it went or came, in a box of its own, as text and as nothing else. */
function Sent({ label, text }: { label: string; text: string }) {
  return (
    <div className="grid gap-1">
      <p className="text-xs text-muted-foreground">{label}</p>
      <pre
        aria-label={label}
        className="max-h-64 overflow-auto rounded-md bg-muted/40 px-3 py-2 font-mono text-xs leading-5 wrap-anywhere whitespace-pre-wrap"
      >
        {text}
      </pre>
    </div>
  )
}

/**
 * What came of a test: what the model answered, which is whatever it wrote and so text and
 * nothing else, how long it took and what it cost, and what was sent to the model, as it went.
 */
function Outcome({ test }: { test: AiTest }) {
  const tokens = tokensOf(test)
  return (
    <section aria-label="What came of the test" className="grid gap-3 rounded-lg border p-3">
      <Sent label="The answer of the model" text={test.reply} />
      <dl className="grid gap-x-6 gap-y-2 text-sm sm:grid-cols-2">
        <div className="grid min-w-0 gap-0.5">
          <dt className="text-muted-foreground">Model</dt>
          <dd className="truncate font-mono text-xs" title={test.model}>
            {test.model}
          </dd>
        </div>
        <div className="grid gap-0.5">
          <dt className="text-muted-foreground">Time</dt>
          <dd className="tabular-nums">{formatDuration(test.durationMs)}</dd>
        </div>
        <div className="grid gap-0.5">
          <dt className="text-muted-foreground">Requests</dt>
          <dd>{requestsOf(test.requests)}</dd>
        </div>
        {tokens === null ? null : (
          <div className="grid gap-0.5">
            <dt className="text-muted-foreground">Tokens</dt>
            <dd className="tabular-nums">{tokens}</dd>
          </div>
        )}
      </dl>
      <section aria-label="What's sent to the model" className="grid gap-2">
        <h3 className="text-sm font-medium">What&apos;s sent to the model</h3>
        <p className="text-xs text-muted-foreground">
          The instructions of the test, <code className="font-mono">{test.sent.prompt}</code>, and
          its message, as they went. The test sends no data of a webhook.
        </p>
        <Sent label="The instructions" text={test.sent.system} />
        <Sent label="The message" text={test.sent.user} />
      </section>
    </section>
  )
}

/**
 * The button that asks the model for a word, and what came of it. A test is a request to the
 * provider, and counts for the daily limit, so the status is asked for again afterwards.
 */
export function TestAi() {
  const client = useQueryClient()
  const test = $api.useMutation("post", "/api/ai/test", {
    // Also after a refusal: a request that went counts, also when no answer came.
    onSettled: () => void client.invalidateQueries({ queryKey: ["get", "/api/ai/status"] }),
  })

  return (
    <div className="grid justify-items-start gap-3">
      <Button variant="outline" disabled={test.isPending} onClick={() => test.mutate({})}>
        {test.isPending ? (
          <Loader2Icon aria-hidden="true" className="animate-spin" />
        ) : (
          <SparklesIcon aria-hidden="true" />
        )}
        Test connection
      </Button>
      {/* Said when it is there, for whoever does not see it come. */}
      <div aria-live="polite" className="w-full">
        {test.isError ? (
          <p role="alert" className="text-sm text-red-800 dark:text-red-300">
            {messageOf(test.error)}
          </p>
        ) : null}
        {test.data ? <Outcome test={test.data} /> : null}
      </div>
    </div>
  )
}
