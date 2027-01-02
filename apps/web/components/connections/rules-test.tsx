"use client"

import { keepPreviousData } from "@tanstack/react-query"
import { XIcon } from "lucide-react"
import Link from "next/link"
import { useId, useMemo } from "react"

import { Button } from "@workspace/ui/components/button"
import { Skeleton } from "@workspace/ui/components/skeleton"
import { cn } from "@workspace/ui/lib/utils"

import { TEXT_LINK } from "@/components/guide-link"
import { Problem } from "@/components/problem"
import { useSettled } from "@/hooks/use-settled"
import { $api } from "@/lib/api/query"
import {
  type FilterTest,
  PREVIEW_DELAY,
  type PreviewAsk,
  previewAsk,
  previewWords,
} from "@/lib/connections/preview"
import type { RuleRow } from "@/lib/connections/rules"
import { shortId } from "@/lib/format"
import { eventPath } from "@/lib/navigation"

/**
 * The events of one kind that a test shows, each a link to its page. The page opens in a tab of
 * its own, so that the form keeps what was typed.
 */
function SampleIds({ label, ids }: { label: string; ids: readonly string[] }) {
  if (ids.length === 0) {
    return null
  }
  return (
    <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
      <span className="text-muted-foreground">{label}</span>
      {ids.map((id) => (
        <Link
          key={id}
          href={eventPath(id)}
          target="_blank"
          className={cn(TEXT_LINK, "font-mono text-xs")}
        >
          {shortId(id)}
        </Link>
      ))}
    </div>
  )
}

/**
 * What the API says of the rules: the same question while the rules stay the same, and the last
 * answer on the screen while the next one is on its way.
 */
function Tested({ body }: { body: FilterTest }) {
  const test = $api.useQuery(
    "post",
    "/api/connections/test-filter",
    { body },
    { placeholderData: keepPreviousData }
  )
  if (test.isPending) {
    return (
      <div role="status" aria-label="Loading the test of the rules" className="grid gap-2">
        <Skeleton className="h-4 w-full max-w-md" />
        <Skeleton className="h-4 w-48" />
      </div>
    )
  }
  if (test.isError) {
    return <Problem error={test.error} onRetry={() => void test.refetch()} />
  }
  const preview = test.data
  return (
    <div className="grid gap-2" aria-busy={test.isPlaceholderData || undefined}>
      <p>{previewWords(preview)}</p>
      <SampleIds label="Match" ids={preview.sampleMatchedIds} />
      <SampleIds label="Filtered" ids={preview.sampleUnmatchedIds} />
    </div>
  )
}

/** What a test came to, for the rules as they were when the typing stopped. */
function TestResult({ ask }: { ask: PreviewAsk }) {
  switch (ask.kind) {
    case "noSource":
      return <p className="text-muted-foreground">Choose a source to test the rules against.</p>
    case "problem":
      return <p className="text-destructive">{ask.problem}</p>
    case "test":
      return <Tested body={ask.body} />
  }
}

/**
 * The rules of a form, held against the most recent events of its source, and nothing saved. It
 * follows the rules: each time the typing stops, it asks again. The rules that it starts with are
 * tested at once.
 *
 * @param onStop takes it away
 */
export function RulesTest({
  sourceId,
  rows,
  onStop,
}: {
  sourceId: string
  rows: readonly RuleRow[]
  onStop: () => void
}) {
  const headingId = useId()
  // A text, so that the same rules are the same question however often the form is drawn.
  const settled = useSettled(JSON.stringify(previewAsk(sourceId, rows)), PREVIEW_DELAY)
  const ask = useMemo(() => JSON.parse(settled) as PreviewAsk, [settled])

  return (
    <section
      aria-labelledby={headingId}
      className="grid gap-2 rounded-lg border border-dashed p-3 text-sm"
    >
      <div className="flex items-center justify-between gap-2">
        <h3 id={headingId} className="font-medium">
          Test against recent events
        </h3>
        <Button type="button" variant="ghost" size="sm" aria-label="Stop testing" onClick={onStop}>
          <XIcon aria-hidden="true" />
          Stop
        </Button>
      </div>
      <div aria-live="polite">
        <TestResult ask={ask} />
      </div>
    </section>
  )
}
