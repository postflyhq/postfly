import { describe, expect, it } from "vitest"

import { PREVIEW_DELAY, previewAsk, previewWords } from "./preview"
import { NEW_RULE, type RuleRow, rowsOf } from "./rules"

const SOURCE = "0193a6b2-7c1e-7000-8000-000000000001"

const preview = (evaluated: number, matched: number) => ({
  evaluated,
  matched,
  sampleMatchedIds: [],
  sampleUnmatchedIds: [],
})

describe("previewAsk", () => {
  it("tests the rules of the rows against the events of the source", () => {
    const rows = rowsOf([
      { path: "$.type", op: "eq", value: "invoice.paid" },
      { header: "X-Kind", op: "in", value: ["a", "b"] },
    ])

    expect(previewAsk(SOURCE, rows)).toEqual({
      kind: "test",
      body: {
        sourceId: SOURCE,
        filterRules: [
          { path: "$.type", op: "eq", value: "invoice.paid" },
          { header: "X-Kind", op: "in", value: ["a", "b"] },
        ],
      },
    })
  })

  it("tests no rules too, which every event matches", () => {
    expect(previewAsk(SOURCE, [])).toEqual({
      kind: "test",
      body: { sourceId: SOURCE, filterRules: [] },
    })
  })

  it("sends what the rows say, and leaves to the API what only the API can see", () => {
    const rows: RuleRow[] = [{ key: 1, fields: { ...NEW_RULE, where: "$.type", value: "" } }]

    expect(previewAsk(SOURCE, rows)).toEqual({
      kind: "test",
      body: { sourceId: SOURCE, filterRules: [{ path: "$.type", op: "eq", value: "" }] },
    })
  })

  it("has nothing to test without a source", () => {
    expect(previewAsk("", [])).toEqual({ kind: "noSource" })
  })

  it("says first what the API cannot see, as the form does when it is sent", () => {
    const rows: RuleRow[] = [
      { key: 1, fields: { ...NEW_RULE, where: "$.amount", kind: "number", value: "many" } },
    ]

    expect(previewAsk(SOURCE, rows)).toEqual({
      kind: "problem",
      problem: 'Rule 1: "many" is not a number.',
    })
  })

  it("waits for half a second of quiet", () => {
    expect(PREVIEW_DELAY).toBe(500)
  })
})

describe("previewWords", () => {
  it.each([
    [0, 0, "The source has no events yet to test the rules against."],
    [1, 1, "The most recent event matches, and would go to the destination."],
    [1, 0, "The most recent event does not match, and would be filtered."],
    [100, 100, "All of the 100 most recent events match, and would go to the destination."],
    [100, 0, "None of the 100 most recent events match: they would be filtered."],
    [
      100,
      37,
      "37 of the 100 most recent events match, and would go to the destination. The other 63" +
        " events would be filtered.",
    ],
    [
      2,
      1,
      "1 of the 2 most recent events matches, and would go to the destination. The other one" +
        " would be filtered.",
    ],
  ])("says what %i events of which %i match came to", (evaluated, matched, words) => {
    expect(previewWords(preview(evaluated, matched))).toBe(words)
  })
})
