import type { components } from "../api/schema"

export type FailureExplanation = components["schemas"]["FailureExplanationView"]
export type Confidence = components["schemas"]["ExplanationConfidence"]

/** How sure the model is, in words. */
export const CONFIDENCE_WORDS: Record<Confidence, string> = {
  low: "Low confidence",
  medium: "Medium confidence",
  high: "High confidence",
}

/**
 * When the model was asked, in words before its time: now, or before and kept since then for the
 * number of attempts that the delivery has. `Kept from a question after 3 attempts, at`.
 */
export function askedWords(
  explanation: Pick<FailureExplanation, "cached" | "attemptCount">
): string {
  const after = `after ${explanation.attemptCount === 1 ? "1 attempt" : `${explanation.attemptCount} attempts`}`
  return explanation.cached ? `Kept from a question ${after}, at` : `Asked ${after}, at`
}
