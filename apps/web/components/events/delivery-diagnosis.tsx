"use client"

import { Skeleton } from "@workspace/ui/components/skeleton"

import { ExplainFailure } from "@/components/events/explain-failure"
import { Problem } from "@/components/problem"
import { $api } from "@/lib/api/query"
import { CATEGORY_WORDS, scopeWords } from "@/lib/deliveries/diagnosis"
import { formatTime } from "@/lib/format"

// The red of a failed delivery, for the words about what went wrong.
const WRONG = "text-red-800 dark:text-red-300"

/**
 * Why a delivery fails, as the API diagnoses it: the category, what the failure is about and
 * since when, in a sentence, what the diagnosis goes by, and what to look at. No model writes
 * any of it. While the AI features are on, a model can explain it too, below it.
 *
 * It asks when it appears and not again by itself: the card that shows it gives it a `key` of
 * the number of attempts, so that it appears anew, and asks again, after each attempt.
 *
 * @param number the number of the delivery among those of its event
 * @param now the current time, to write the times by
 */
export function DeliveryDiagnosis({
  deliveryId,
  number,
  now,
}: {
  deliveryId: string
  number: number
  now: number
}) {
  const diagnosis = $api.useQuery("get", "/api/deliveries/{id}/diagnosis", {
    params: { path: { id: deliveryId } },
  })
  const label = `Why delivery ${number} fails`
  if (diagnosis.data === undefined) {
    return (
      <section aria-label={label} className="border-t px-3 py-3 text-sm">
        {diagnosis.isError ? (
          <Problem error={diagnosis.error} onRetry={() => void diagnosis.refetch()} />
        ) : (
          <div role="status" aria-label={`Loading why delivery ${number} fails`}>
            <Skeleton className="h-4 w-2/3" />
          </div>
        )}
      </section>
    )
  }
  const { category, scope, since, summary, evidence, suggestions } = diagnosis.data
  return (
    <section aria-label={label} className="grid gap-2 border-t px-3 py-3 text-sm">
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <span className={`font-medium ${WRONG}`}>{CATEGORY_WORDS[category]}</span>
        <span className="text-muted-foreground">
          {scopeWords(scope)}, since{" "}
          <time dateTime={since} title={since} className="whitespace-nowrap tabular-nums">
            {formatTime(since, now)}
          </time>
        </span>
      </div>
      <p>{summary}</p>
      {evidence.length > 0 ? (
        <ul aria-label="What this goes by" className="grid list-disc gap-1 pl-5">
          {evidence.map((line) => (
            <li key={line} className="text-muted-foreground">
              {line}
            </li>
          ))}
        </ul>
      ) : null}
      <details className="group">
        <summary className="w-fit cursor-pointer rounded-sm text-muted-foreground outline-none select-none hover:text-foreground focus-visible:ring-3 focus-visible:ring-ring/50">
          What to look at
        </summary>
        <ul className="grid list-disc gap-1 pt-2 pl-5">
          {suggestions.map((line) => (
            <li key={line}>{line}</li>
          ))}
        </ul>
      </details>
      <ExplainFailure deliveryId={deliveryId} number={number} now={now} />
    </section>
  )
}
