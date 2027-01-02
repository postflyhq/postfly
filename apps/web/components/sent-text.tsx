/**
 * A text as it went to a model or came from one, in a box of its own, as text and as nothing
 * else: a model writes whatever it writes, and what went has data of webhooks.
 */
export function SentText({ label, text }: { label: string; text: string }) {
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
