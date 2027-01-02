"use client"

import { useQueryClient } from "@tanstack/react-query"
import { Loader2Icon, RefreshCwIcon, SparklesIcon } from "lucide-react"
import { useState } from "react"

import { Badge } from "@workspace/ui/components/badge"
import { Button } from "@workspace/ui/components/button"

import { SentToModel } from "@/components/sent-to-model"
import { messageOf } from "@/lib/api/errors"
import { $api } from "@/lib/api/query"
import { askedWords, CONFIDENCE_WORDS, type FailureExplanation } from "@/lib/deliveries/explanation"
import { formatTime } from "@/lib/format"

/**
 * What the model said about a failure: its words as text and nothing else, how sure it is, when
 * it was asked, and what went to it.
 */
function Explained({
  explanation,
  number,
  now,
  asking,
  onRegenerate,
}: {
  explanation: FailureExplanation
  number: number
  now: number
  asking: boolean
  onRegenerate: () => void
}) {
  const { summary, likelyCause, suggestedFixes, confidence, createdAt } = explanation
  return (
    <section
      aria-label={`AI explanation of delivery ${number}`}
      className="grid gap-2 rounded-lg border p-3"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
          <Badge variant="outline" className="gap-1">
            <SparklesIcon aria-hidden="true" />
            AI explanation
          </Badge>
          <span className="text-muted-foreground">{CONFIDENCE_WORDS[confidence]}</span>
        </div>
        <Button type="button" variant="ghost" size="sm" disabled={asking} onClick={onRegenerate}>
          {asking ? (
            <Loader2Icon aria-hidden="true" className="animate-spin" />
          ) : (
            <RefreshCwIcon aria-hidden="true" />
          )}
          Regenerate
        </Button>
      </div>
      <p className="wrap-anywhere whitespace-pre-wrap">{summary}</p>
      <div className="grid gap-0.5">
        <p className="text-xs text-muted-foreground">Likely cause</p>
        <p className="wrap-anywhere whitespace-pre-wrap">{likelyCause}</p>
      </div>
      {suggestedFixes.length > 0 ? (
        <div className="grid gap-0.5">
          <p className="text-xs text-muted-foreground">Suggested fixes</p>
          <ul aria-label="Suggested fixes" className="grid list-disc gap-1 pl-5">
            {suggestedFixes.map((fix, index) => (
              // The model can write a fix twice, and the list never changes in place.
              <li key={index} className="wrap-anywhere whitespace-pre-wrap">
                {fix}
              </li>
            ))}
          </ul>
        </div>
      ) : null}
      <p className="text-xs text-muted-foreground">
        {askedWords(explanation)}{" "}
        <time dateTime={createdAt} title={createdAt} className="whitespace-nowrap tabular-nums">
          {formatTime(createdAt, now)}
        </time>
        .
      </p>
      <SentToModel answer={explanation} />
    </section>
  )
}

/**
 * The button that asks the model why the delivery fails, and what it answered. The answer stays
 * on the screen while Regenerate asks again. A question counts for the daily limit, so the status
 * is asked for again afterwards.
 */
function Explain({ deliveryId, number, now }: { deliveryId: string; number: number; now: number }) {
  const client = useQueryClient()
  // The last answer, which a question that is on its way would take off the mutation.
  const [shown, setShown] = useState<FailureExplanation | null>(null)
  const explain = $api.useMutation("post", "/api/deliveries/{id}/explain", {
    onSuccess: (answer) => setShown(answer),
    // Also after a refusal: a request that went counts, also when no answer came.
    onSettled: () => void client.invalidateQueries({ queryKey: ["get", "/api/ai/status"] }),
  })
  const ask = (regenerate: boolean) =>
    explain.mutate({
      params: { path: { id: deliveryId } },
      body: regenerate ? { regenerate: true } : {},
    })

  return (
    <div className="grid gap-2">
      {shown === null ? (
        <Button
          type="button"
          variant="outline"
          size="sm"
          className="w-fit"
          disabled={explain.isPending}
          onClick={() => ask(false)}
        >
          {explain.isPending ? (
            <Loader2Icon aria-hidden="true" className="animate-spin" />
          ) : (
            <SparklesIcon aria-hidden="true" />
          )}
          Explain this failure
        </Button>
      ) : null}
      {/* Said when it is there, for whoever does not see it come. */}
      <div aria-live="polite" className="grid gap-2">
        {explain.isError ? (
          <p role="alert" className="text-sm text-red-800 dark:text-red-300">
            {messageOf(explain.error)}
          </p>
        ) : null}
        {shown ? (
          <Explained
            explanation={shown}
            number={number}
            now={now}
            asking={explain.isPending}
            onRegenerate={() => ask(true)}
          />
        ) : null}
      </div>
    </div>
  )
}

/**
 * A model's explanation of why a delivery fails, beside the diagnosis of Postfly. It is there
 * only while the AI features are on: the diagnosis needs no model.
 *
 * @param number the number of the delivery among those of its event
 * @param now the current time, to write the times by
 */
export function ExplainFailure({
  deliveryId,
  number,
  now,
}: {
  deliveryId: string
  number: number
  now: number
}) {
  const status = $api.useQuery("get", "/api/ai/status")
  return status.data?.enabled ? <Explain deliveryId={deliveryId} number={number} now={now} /> : null
}
