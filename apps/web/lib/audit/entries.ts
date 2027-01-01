import type { components } from "../api/schema"
import { shortId } from "../format"
import {
  API_KEYS_PATH,
  connectionPath,
  destinationPath,
  eventPath,
  sourcePath,
} from "../navigation"

export type AuditEntry = components["schemas"]["AuditEntryView"]
export type AuditAction = components["schemas"]["AuditAction"]
export type AuditActorType = components["schemas"]["AuditActorType"]
export type AuditResult = components["schemas"]["AuditResult"]

/**
 * What each action asks for, in words that fit whatever came of it: an entry has its result
 * beside it, and a refusal is of what was asked, not of what was done.
 */
export const ACTIONS = {
  "user.setup": "Set up Postfly",
  "user.sign_in": "Sign in",
  "user.sign_out": "Sign out",
  "api_key.create": "Create an API key",
  "api_key.revoke": "Revoke an API key",
  "source.create": "Create a source",
  "source.update": "Change a source",
  "source.rotate_secret": "Give a source a new secret",
  "source.delete": "Delete a source",
  "destination.create": "Create a destination",
  "destination.update": "Change a destination",
  "destination.pause": "Pause a destination",
  "destination.resume": "Resume a destination",
  "destination.test": "Send a test request",
  "destination.delete": "Delete a destination",
  "connection.create": "Create a connection",
  "connection.update": "Change a connection",
  "connection.delete": "Delete a connection",
  "event.replay": "Replay an event",
  "delivery.retry": "Retry a delivery",
  "delivery.bulk_retry": "Retry what failed at a destination",
  "mcp.tool_call": "Call a tool of the MCP server",
  "ai.request": "Ask the AI model",
  read: "Read",
} as const satisfies Record<AuditAction, string>

/** The words of an action, or its name for one that this app does not know yet. */
export function actionLabel(action: string): string {
  return (ACTIONS as Record<string, string>)[action] ?? action
}

/** Who does things, as the list of entries can be narrowed to them. */
export const ACTORS = [
  { value: "user", label: "A user" },
  { value: "api_key", label: "An API key" },
  { value: "mcp", label: "An AI agent" },
  { value: "system", label: "Postfly" },
] as const satisfies readonly { value: AuditActorType; label: string }[]

/** What came of a request, in the order in which they ask for a look: the faults last. */
export const RESULTS = [
  { value: "ok", label: "Done" },
  { value: "denied", label: "Refused" },
  { value: "error", label: "Failed" },
] as const satisfies readonly { value: AuditResult; label: string }[]

/** The words of a result, or its name for one that this app does not know yet. */
export function resultLabel(result: string): string {
  return RESULTS.find((known) => known.value === result)?.label ?? result
}

/**
 * Who did it, in words: the email address of a user, the prefix of a key, that of the key of an
 * AI agent, or Postfly itself.
 * A sign-in that failed for an address that no account has has nobody, and the address that
 * was typed is not kept.
 */
export function actorOf(entry: Pick<AuditEntry, "actorType" | "actorLabel">): string {
  switch (entry.actorType) {
    case "user":
      return entry.actorLabel ?? "An unknown address"
    case "api_key":
      return entry.actorLabel ? `API key ${entry.actorLabel}` : "An API key"
    case "mcp":
      return entry.actorLabel ? `AI agent, key ${entry.actorLabel}` : "An AI agent"
    case "system":
      return "Postfly"
    default:
      return entry.actorLabel ?? entry.actorType
  }
}

/**
 * Where the thing of an entry is, or `null` for one that has no page: a user, a request that
 * only read, and a delivery whose event the entry does not name. A delivery is on the page of
 * its event. A thing that was deleted since then has a page that says so.
 */
export function targetPath(
  entry: Pick<AuditEntry, "targetType" | "targetId" | "details">
): string | null {
  const id = entry.targetId
  if (id === null) {
    return null
  }
  switch (entry.targetType) {
    case "source":
      return sourcePath(id)
    case "destination":
      return destinationPath(id)
    case "connection":
      return connectionPath(id)
    case "event":
      return eventPath(id)
    case "delivery":
      return entry.details.eventId ? eventPath(entry.details.eventId) : null
    case "api_key":
      return API_KEYS_PATH
    default:
      return null
  }
}

/** What each kind of thing is called, before its id. */
const KINDS = {
  user: "User",
  api_key: "API key",
  source: "Source",
  destination: "Destination",
  connection: "Connection",
  event: "Event",
  delivery: "Delivery",
} as const satisfies Record<components["schemas"]["AuditTargetType"], string>

/**
 * The thing of an entry, in words: its kind and the start of its id, or `null` for an entry
 * that has none.
 */
export function targetLabel(entry: Pick<AuditEntry, "targetType" | "targetId">): string | null {
  if (entry.targetType === null || entry.targetId === null) {
    return null
  }
  const kind = (KINDS as Record<string, string>)[entry.targetType] ?? entry.targetType
  return `${kind} ${shortId(entry.targetId)}`
}

/**
 * The number of the delivery that an entry is about, among the deliveries of its event, or
 * `null` for an entry about the event itself or about a delivery that the event no longer has.
 *
 * @param numbers the number of each delivery of the event, by its id (`storyOf`)
 */
export function deliveryNumberOf(
  entry: Pick<AuditEntry, "targetType" | "targetId">,
  numbers: ReadonlyMap<string, number>
): number | null {
  if (entry.targetType !== "delivery" || entry.targetId === null) {
    return null
  }
  return numbers.get(entry.targetId) ?? null
}
