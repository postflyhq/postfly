import type { components } from "../api/schema"
import { type RuleRow, rulesOf, rulesProblem } from "./rules"

export type FilterTest = components["schemas"]["FilterTest"]
export type FilterPreview = components["schemas"]["FilterPreviewView"]

/** How long the rules stay as they are before they are tested again: half a second. */
export const PREVIEW_DELAY = 500

/**
 * What a test of the rules of a form asks: the test of the API, or what the form has to say
 * first. A form without a source has nothing to test the rules against, and a rule with a value
 * that was to be a number and is none would be tested as text, which is not what it says.
 */
export type PreviewAsk =
  { kind: "test"; body: FilterTest } | { kind: "noSource" } | { kind: "problem"; problem: string }

export function previewAsk(sourceId: string, rows: readonly RuleRow[]): PreviewAsk {
  if (sourceId === "") {
    return { kind: "noSource" }
  }
  const problem = rulesProblem(rows)
  return problem === undefined
    ? { kind: "test", body: { sourceId, filterRules: rulesOf(rows) } }
    : { kind: "problem", problem }
}

/** What a test of the rules came to, in a sentence or two. */
export function previewWords({ evaluated, matched }: FilterPreview): string {
  if (evaluated === 0) {
    return "The source has no events yet to test the rules against."
  }
  const recent = evaluated === 1 ? "the most recent event" : `the ${evaluated} most recent events`
  if (matched === evaluated) {
    return evaluated === 1
      ? "The most recent event matches, and would go to the destination."
      : `All of ${recent} match, and would go to the destination.`
  }
  if (matched === 0) {
    return evaluated === 1
      ? "The most recent event does not match, and would be filtered."
      : `None of ${recent} match: they would be filtered.`
  }
  const filtered = evaluated - matched
  return (
    `${matched} of ${recent} ${matched === 1 ? "matches" : "match"}, and would go to the ` +
    `destination. The other ${filtered === 1 ? "one" : `${filtered} events`} would be filtered.`
  )
}
