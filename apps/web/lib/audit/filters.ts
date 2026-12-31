import type { operations } from "../api/schema"
import { MINUTE } from "../clock"
import { type Range, RANGES } from "../events/filters"

/** What the audit log can be asked for. */
export type AuditQuery = NonNullable<operations["listAuditLog"]["parameters"]["query"]>

/**
 * What the list of the audit log is narrowed by. It is in the address of the page, as the
 * filters of the events are.
 */
export interface AuditFilters {
  /** Who did it: a user, an API key or Postfly. */
  actorType: string | null
  /** What was done, or asked for. */
  action: string | null
  /** What came of it. */
  result: string | null
  /** How far back the list goes, as far as the list of events can. */
  range: Range | null
}

export const NO_AUDIT_FILTERS: AuditFilters = {
  actorType: null,
  action: null,
  result: null,
  range: null,
}

const NAMES = ["actorType", "action", "result", "range"] as const

/** How many entries a page of the list has. */
export const AUDIT_PAGE_SIZE = 50

/**
 * The filters that an address names: `?actorType=api_key&action=source.delete&result=denied`.
 *
 * The values of the API are taken as they are, and the API says what it thinks of them. The
 * range is a word of the pages, and one that they do not know narrows nothing.
 */
export function auditFiltersIn(params: URLSearchParams): AuditFilters {
  const range = params.get("range")
  return {
    actorType: params.get("actorType") || null,
    action: params.get("action") || null,
    result: params.get("result") || null,
    range: RANGES.find((known) => known.value === range)?.value ?? null,
  }
}

/** The query string that names these filters, with its question mark, or nothing for none. */
export function auditSearchOf(filters: AuditFilters): string {
  const params = new URLSearchParams()
  for (const name of NAMES) {
    const value = filters[name]
    if (value) {
      params.set(name, value)
    }
  }
  const search = params.toString()
  return search ? `?${search}` : ""
}

/** Whether the list is narrowed by anything. */
export function isAuditNarrowed(filters: AuditFilters): boolean {
  return auditSearchOf(filters) !== ""
}

/**
 * What to ask the API for: a page of the entries that fit the filters.
 *
 * @param now the current time. A range reaches back from it.
 * @param cursor the place in the list where the page starts, or `null` for the newest entries
 */
export function auditQueryOf(
  filters: AuditFilters,
  now: number,
  cursor: string | null
): AuditQuery {
  const range = RANGES.find((known) => known.value === filters.range)
  return {
    // Whatever the address says. The API refuses a value that is none of its own, and says so.
    ...(filters.actorType ? { actorType: filters.actorType as AuditQuery["actorType"] } : {}),
    ...(filters.action ? { action: filters.action as AuditQuery["action"] } : {}),
    ...(filters.result ? { result: filters.result as AuditQuery["result"] } : {}),
    ...(range ? { from: new Date(now - range.minutes * MINUTE).toISOString() } : {}),
    ...(cursor ? { cursor } : {}),
    limit: AUDIT_PAGE_SIZE,
  }
}
