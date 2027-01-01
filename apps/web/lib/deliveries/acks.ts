import type { components } from "@/lib/api/schema"

type Attempt = components["schemas"]["AttemptView"]
type AckStatus = components["schemas"]["AckStatus"]

/** What came of the wait for an acknowledgement, in words. */
export const ACK_WORDS: Record<AckStatus, string> = {
  succeeded: "The work is done",
  failed: "The work failed",
  expired: "None came in time",
}

/** The acknowledgement of an attempt, as the page shows it. */
export type AckNote = {
  words: string
  /** When it came, or when Postfly found the time for it up. */
  at: string
  /** What the destination said, as it said it. */
  message: string | null
}

/**
 * The acknowledgement of an attempt, or `null` for an attempt that has none: one of a
 * destination that answers at once, or one that still awaits it.
 */
export function ackOf(attempt: Attempt): AckNote | null {
  if (attempt.ackStatus === null || attempt.ackedAt === null) {
    return null
  }
  return {
    words: ACK_WORDS[attempt.ackStatus] ?? attempt.ackStatus,
    at: attempt.ackedAt,
    message: attempt.ackMessage,
  }
}
