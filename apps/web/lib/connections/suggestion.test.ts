import { describe, expect, it } from "vitest"

import { newConnectionForm } from "./form"
import { NEW_RULE, rulesOf } from "./rules"
import { type FilterSuggestion, sentOf, withSuggestion } from "./suggestion"

const SOURCE = "0193a6b2-7c1e-7000-8000-000000000001"

const sent = (user: string) => ({ prompt: "filter-suggestion.v1", system: "You suggest…", user })

function suggestion(change: Partial<FilterSuggestion> = {}): FilterSuggestion {
  return {
    filterRules: [
      { header: "X-GitHub-Event", op: "eq", value: "push" },
      { path: "$.ref", op: "eq", value: "refs/heads/main" },
    ],
    explanation: "Pushes to the main branch.",
    unsupported: null,
    preview: { evaluated: 3, matched: 1, sampleMatchedIds: [], sampleUnmatchedIds: [] },
    model: "gpt-test",
    durationMs: 812,
    requests: 1,
    inputTokens: 1800,
    outputTokens: 90,
    sent: [sent("The admin describes …")],
    ...change,
  }
}

describe("withSuggestion", () => {
  it("puts the rules of the suggestion in the place of those of the form", () => {
    const form = {
      ...newConnectionForm(SOURCE),
      name: "Pushes",
      rules: [{ key: 1, fields: { ...NEW_RULE, where: "$.type", value: "typed" } }],
    }

    const filled = withSuggestion(form, suggestion(), 2)

    expect(filled).toEqual({
      ...form,
      rules: [
        {
          key: 2,
          fields: {
            target: "header",
            where: "X-GitHub-Event",
            condition: "eq",
            kind: "text",
            value: "push",
          },
          came: { header: "X-GitHub-Event", op: "eq", value: "push" },
        },
        {
          key: 3,
          fields: {
            target: "path",
            where: "$.ref",
            condition: "eq",
            kind: "text",
            value: "refs/heads/main",
          },
          came: { path: "$.ref", op: "eq", value: "refs/heads/main" },
        },
      ],
    })
    // Sent as the suggestion has them.
    expect(rulesOf(filled.rules)).toEqual(suggestion().filterRules)
  })

  it("keeps a rule that the fields cannot show as it came", () => {
    const mixed = { path: "$.tier", op: "in" as const, value: ["gold", 3] }

    const filled = withSuggestion(
      newConnectionForm(SOURCE),
      suggestion({ filterRules: [mixed] }),
      1
    )

    expect(filled.rules).toEqual([{ key: 1, fields: null, came: mixed }])
    expect(rulesOf(filled.rules)).toEqual([mixed])
  })

  it("leaves the form as it is when the rules cannot do what was described", () => {
    const form = {
      ...newConnectionForm(SOURCE),
      rules: [{ key: 1, fields: { ...NEW_RULE, where: "$.type", value: "typed" } }],
    }

    expect(
      withSuggestion(
        form,
        suggestion({ filterRules: [], unsupported: "Make two connections.", preview: null }),
        2
      )
    ).toBe(form)
  })

  it("empties the rules when every event is to go", () => {
    const form = {
      ...newConnectionForm(SOURCE),
      rules: [{ key: 1, fields: { ...NEW_RULE, where: "$.type", value: "typed" } }],
    }

    expect(withSuggestion(form, suggestion({ filterRules: [] }), 2).rules).toEqual([])
  })
})

describe("sentOf", () => {
  it("has the instructions once, and each message that went", () => {
    expect(sentOf([sent("First."), sent("Again.")])).toEqual({
      prompt: "filter-suggestion.v1",
      system: "You suggest…",
      messages: [
        { label: "The message", text: "First." },
        { label: "The message that asked again", text: "Again." },
      ],
    })
  })
})
