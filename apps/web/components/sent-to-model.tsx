import { SentText } from "@/components/sent-text"
import type { components } from "@/lib/api/schema"
import { formatDuration } from "@/lib/format"
import { requestsOf, sentOf } from "@/lib/settings/ai"

/** An answer of a model, with what went to it for the answer. */
type Answered = {
  model: string
  durationMs: number
  requests: number
  sent: components["schemas"]["AiDisclosure"][]
}

/**
 * What went to the model for an answer, as it went, behind a summary that opens it: the
 * instructions, and each message, as text and as nothing else.
 */
export function SentToModel({ answer }: { answer: Answered }) {
  const sent = sentOf(answer.sent)
  return (
    <details className="group">
      <summary className="w-fit cursor-pointer rounded-sm text-muted-foreground outline-none select-none hover:text-foreground focus-visible:ring-3 focus-visible:ring-ring/50">
        What&apos;s sent to the model
      </summary>
      <section aria-label="What's sent to the model" className="grid gap-2 pt-2">
        <p className="text-xs wrap-anywhere text-muted-foreground">
          The instructions, <code className="font-mono">{sent.prompt}</code>, and the message, as
          they went to <code className="font-mono">{answer.model}</code>, in{" "}
          {formatDuration(answer.durationMs)}: {requestsOf(answer.requests)}.
        </p>
        <SentText label="The instructions" text={sent.system} />
        {sent.messages.map((message) => (
          <SentText key={message.label} label={message.label} text={message.text} />
        ))}
      </section>
    </details>
  )
}
