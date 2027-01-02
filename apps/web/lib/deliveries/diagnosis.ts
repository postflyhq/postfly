import type { components } from "../api/schema"
import type { Delivery } from "./story"

export type Diagnosis = components["schemas"]["Diagnosis"]
export type FailureCategory = components["schemas"]["FailureCategory"]
export type FailureScope = components["schemas"]["FailureScope"]
export type FailureGroup = components["schemas"]["FailureGroup"]
export type FailedDeliveries = components["schemas"]["FailedDeliveries"]

/** What the page calls a category of failure, in a few words. */
export const CATEGORY_WORDS: Record<FailureCategory, string> = {
  dns_failure: "Host name not found",
  connection_refused: "Connection refused",
  tls_error: "TLS failed",
  timeout: "Timed out",
  ssrf_blocked: "Address not allowed",
  auth_rejected: "Not authorized",
  not_found: "Not found",
  payload_rejected: "Payload refused",
  rate_limited: "Rate limited",
  server_error: "Server error",
  ack_failed: "Acknowledged as failed",
  ack_timeout: "Not acknowledged in time",
  unknown: "Other failure",
}

/** What the failure of one delivery is about, in the words of its card. */
const SCOPE_WORDS: Record<FailureScope, string> = {
  event: "About this delivery",
  destination: "About the destination",
}

/** What the failures of a group of deliveries are about, after their count and category. */
const GROUP_SCOPE_WORDS: Record<FailureScope, string> = {
  event: "about these deliveries",
  destination: "about the destination",
}

/** What the failure of a delivery is about: this delivery, or everything to its destination. */
export function scopeWords(scope: FailureScope): string {
  return SCOPE_WORDS[scope]
}

/** A group of failed deliveries in a line: "37 Not authorized, about the destination". */
export function groupWords(group: Pick<FailureGroup, "count" | "category" | "scope">): {
  what: string
  about: string
} {
  return {
    what: `${group.count} ${CATEGORY_WORDS[group.category]}`,
    about: GROUP_SCOPE_WORDS[group.scope],
  }
}

/**
 * Whether the API says why a delivery fails: its latest attempt failed. A delivery that waits
 * for a retry or has failed has an attempt that failed last, and one without an attempt has
 * nothing to go by.
 */
export function hasDiagnosis(delivery: Pick<Delivery, "state" | "attempts">): boolean {
  return (
    (delivery.state === "FAILED" || delivery.state === "RETRYING") && delivery.attempts.length > 0
  )
}

/**
 * The groups of the failed deliveries to a destination, `undefined` while the API has not
 * answered, and none when the answer does not have the destination: the stats and the groups
 * are asked apart, and a moment apart.
 */
export function groupsAt(
  answer: FailedDeliveries | undefined,
  destinationId: string
): FailureGroup[] | undefined {
  if (answer === undefined) {
    return undefined
  }
  return answer.byDestination.find((row) => row.destinationId === destinationId)?.groups ?? []
}

/**
 * What the groups were asked for by: the failed deliveries as the stats count them, at each
 * destination. The groups are asked for again when it changes, and only then.
 */
export function failedSeen(
  byDestination: readonly { destinationId: string; count: number; lastFailedAt: string }[]
): string {
  return byDestination
    .map((row) => `${row.destinationId} ${row.count} ${row.lastFailedAt}`)
    .join(",")
}
