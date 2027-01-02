"use client"

import { useQueryClient } from "@tanstack/react-query"
import { Loader2Icon, SparklesIcon, Undo2Icon } from "lucide-react"
import { useEffect, useId, useRef, useState } from "react"

import { Badge } from "@workspace/ui/components/badge"
import { Button } from "@workspace/ui/components/button"
import { Field, FieldDescription, FieldLabel } from "@workspace/ui/components/field"
import { Textarea } from "@workspace/ui/components/textarea"

import { SentText } from "@/components/sent-text"
import { Warning } from "@/components/warning"
import { messageOf } from "@/lib/api/errors"
import { $api } from "@/lib/api/query"
import type { ConnectionForm } from "@/lib/connections/form"
import { previewWords } from "@/lib/connections/preview"
import type { RuleRow } from "@/lib/connections/rules"
import { type FilterSuggestion, sentOf, withSuggestion } from "@/lib/connections/suggestion"
import { formatDuration } from "@/lib/format"
import { requestsOf } from "@/lib/settings/ai"

/** A key above those of every row of the form. */
const keyAbove = (form: ConnectionForm) => Math.max(0, ...form.rules.map((row) => row.key)) + 1

/** What went to the model for a suggestion, as it went, behind a summary that opens it. */
function SentToModel({ suggestion }: { suggestion: FilterSuggestion }) {
  const sent = sentOf(suggestion.sent)
  return (
    <details className="group">
      <summary className="w-fit cursor-pointer rounded-sm text-muted-foreground outline-none select-none hover:text-foreground focus-visible:ring-3 focus-visible:ring-ring/50">
        What&apos;s sent to the model
      </summary>
      <section aria-label="What's sent to the model" className="grid gap-2 pt-2">
        <p className="text-xs text-muted-foreground">
          The instructions, <code className="font-mono">{sent.prompt}</code>, and the message, as
          they went to <code className="font-mono">{suggestion.model}</code>, in{" "}
          {formatDuration(suggestion.durationMs)}: {requestsOf(suggestion.requests)}.
        </p>
        <SentText label="The instructions" text={sent.system} />
        {sent.messages.map((message) => (
          <SentText key={message.label} label={message.label} text={message.text} />
        ))}
      </section>
    </details>
  )
}

/**
 * What the model suggested: the words of the model as text and nothing else, with what the
 * rules make of the recent events, or why the rules cannot do it.
 */
function Suggested({
  suggestion,
  onPutBack,
}: {
  suggestion: FilterSuggestion
  onPutBack: (() => void) | null
}) {
  return (
    <section aria-label="The suggestion" className="grid gap-2 rounded-lg border p-3 text-sm">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Badge variant="outline" className="gap-1">
          <SparklesIcon aria-hidden="true" />
          AI-generated
        </Badge>
        {onPutBack ? (
          <Button type="button" variant="ghost" size="sm" onClick={onPutBack}>
            <Undo2Icon aria-hidden="true" />
            Put back the rules before
          </Button>
        ) : null}
      </div>
      {suggestion.unsupported === null ? (
        <>
          {suggestion.explanation === "" ? null : (
            <p className="wrap-anywhere whitespace-pre-wrap">{suggestion.explanation}</p>
          )}
          <p className="text-muted-foreground">
            The rules are in the rows below, and not saved.
            {suggestion.preview ? ` ${previewWords(suggestion.preview)}` : ""}
          </p>
        </>
      ) : (
        <Warning>
          <span className="wrap-anywhere whitespace-pre-wrap">{suggestion.unsupported}</span>
        </Warning>
      )}
      <SentToModel suggestion={suggestion} />
    </section>
  )
}

/**
 * Asks the model for rules that do what the admin describes, and puts them in the rows, where
 * they are saved with the form or not at all. A suggestion counts for the daily limit, so the
 * status is asked for again afterwards.
 */
function Describe({
  form,
  onChange,
}: {
  form: ConnectionForm
  onChange: (form: ConnectionForm) => void
}) {
  const id = useId()
  const client = useQueryClient()
  const [description, setDescription] = useState("")
  // The rows that a suggestion replaced, until they are put back or the suggestion goes.
  const [before, setBefore] = useState<RuleRow[] | null>(null)
  // The form as it is when the answer comes, and not as it was when the question went.
  const latest = useRef(form)
  useEffect(() => {
    latest.current = form
  })
  const suggest = $api.useMutation("post", "/api/ai/filters/suggest", {
    // Also after a refusal: a request that went counts, also when no answer came.
    onSettled: () => void client.invalidateQueries({ queryKey: ["get", "/api/ai/status"] }),
  })

  const ask = () => {
    const sourceId = form.sourceId
    suggest.mutate(
      { body: { sourceId, description } },
      {
        onSuccess: (suggestion) => {
          const now = latest.current
          if (now.sourceId !== sourceId) {
            // The rules are for the webhooks of another source.
            suggest.reset()
            return
          }
          if (suggestion.unsupported === null) {
            setBefore(now.rules)
            onChange(withSuggestion(now, suggestion, keyAbove(now)))
          } else {
            setBefore(null)
          }
        },
      }
    )
  }
  const putBack =
    before === null
      ? null
      : () => {
          onChange({ ...latest.current, rules: before })
          setBefore(null)
          suggest.reset()
        }
  const noSource = form.sourceId === ""

  return (
    <div className="grid gap-3 rounded-lg border border-dashed p-3">
      <Field>
        <FieldLabel htmlFor={`${id}-description`}>Describe the filter</FieldLabel>
        <Textarea
          id={`${id}-description`}
          placeholder="Only the pushes to the main branch"
          value={description}
          onChange={(e) => setDescription(e.target.value)}
        />
        <FieldDescription>
          {noSource
            ? "Choose the source first: the model is told what its recent webhooks were like."
            : "The model suggests rules for it, from what the recent webhooks of the source were" +
              " like. You see them before anything is saved."}
        </FieldDescription>
      </Field>
      <Button
        type="button"
        variant="outline"
        className="w-fit"
        disabled={suggest.isPending || noSource}
        onClick={ask}
      >
        {suggest.isPending ? (
          <Loader2Icon aria-hidden="true" className="animate-spin" />
        ) : (
          <SparklesIcon aria-hidden="true" />
        )}
        Suggest rules
      </Button>
      {/* Said when it is there, for whoever does not see it come. */}
      <div aria-live="polite">
        {suggest.isError ? (
          <p role="alert" className="text-sm text-red-800 dark:text-red-300">
            {messageOf(suggest.error)}
          </p>
        ) : null}
        {suggest.data ? <Suggested suggestion={suggest.data} onPutBack={putBack} /> : null}
      </div>
    </div>
  )
}

/**
 * The description of a filter, from which the model suggests rules. It is there only while the
 * AI features are on: the rules and their test work without them.
 */
export function DescribeFilter({
  form,
  onChange,
}: {
  form: ConnectionForm
  onChange: (form: ConnectionForm) => void
}) {
  const status = $api.useQuery("get", "/api/ai/status")
  return status.data?.enabled ? <Describe form={form} onChange={onChange} /> : null
}
