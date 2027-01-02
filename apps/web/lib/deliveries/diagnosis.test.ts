import { readFileSync } from "node:fs"

import { describe, expect, test } from "vitest"

import {
  CATEGORY_WORDS,
  type FailedDeliveries,
  failedSeen,
  groupsAt,
  groupWords,
  hasDiagnosis,
  scopeWords,
} from "./diagnosis"
import type { Delivery } from "./story"

const document = JSON.parse(
  readFileSync(new URL("../api/openapi.json", import.meta.url), "utf8")
) as { components: { schemas: Record<string, { enum: string[] }> } }
const enumOf = (name: string) => document.components.schemas[name]!.enum

describe("the words of a failure", () => {
  test("name every category of the API, each in words of its own", () => {
    const categories = enumOf("FailureCategory")

    expect(Object.keys(CATEGORY_WORDS).sort()).toEqual([...categories].sort())
    expect(new Set(Object.values(CATEGORY_WORDS)).size).toBe(categories.length)
  })

  test("say what each scope of the API is about", () => {
    for (const scope of enumOf("FailureScope")) {
      expect(scopeWords(scope as "event" | "destination")).toMatch(/^About /)
    }
  })

  test("say a group by its count, its category and its scope", () => {
    expect(groupWords({ count: 37, category: "auth_rejected", scope: "destination" })).toEqual({
      what: "37 Not authorized",
      about: "about the destination",
    })
    expect(groupWords({ count: 1, category: "payload_rejected", scope: "event" })).toEqual({
      what: "1 Payload refused",
      about: "about these deliveries",
    })
  })
})

describe("a diagnosis", () => {
  const attempt = {} as Delivery["attempts"][number]

  test("is asked for a delivery whose latest attempt failed", () => {
    expect(hasDiagnosis({ state: "FAILED", attempts: [attempt] })).toBe(true)
    expect(hasDiagnosis({ state: "RETRYING", attempts: [attempt, attempt] })).toBe(true)
  })

  test("is not asked for one without an attempt, or at another state", () => {
    expect(hasDiagnosis({ state: "FAILED", attempts: [] })).toBe(false)
    for (const state of ["PENDING", "IN_FLIGHT", "AWAITING_ACK", "SUCCEEDED", "FILTERED"]) {
      expect(hasDiagnosis({ state: state as Delivery["state"], attempts: [attempt] })).toBe(false)
    }
  })
})

describe("the groups of the failed deliveries", () => {
  const group = {
    category: "timeout",
    scope: "destination",
    count: 2,
    firstFailedAt: "2026-03-01T13:20:45Z",
    lastFailedAt: "2026-03-01T13:31:12Z",
  } as const
  const answer: FailedDeliveries = {
    total: 2,
    byDestination: [{ destinationId: "a", count: 2, groups: [group] }],
  }

  test("of a destination are those of its row", () => {
    expect(groupsAt(answer, "a")).toEqual([group])
  })

  test("are none for a destination that the answer does not have", () => {
    expect(groupsAt(answer, "b")).toEqual([])
  })

  test("are not known before the answer", () => {
    expect(groupsAt(undefined, "a")).toBeUndefined()
  })

  test("are asked for again when a count or a last failure of the stats changes", () => {
    const row = { destinationId: "a", count: 2, lastFailedAt: "2026-03-01T13:31:12Z" }
    const seen = failedSeen([row])

    expect(failedSeen([{ ...row }])).toBe(seen)
    expect(failedSeen([{ ...row, count: 3 }])).not.toBe(seen)
    expect(failedSeen([{ ...row, lastFailedAt: "2026-03-01T13:40:00Z" }])).not.toBe(seen)
    expect(failedSeen([row, { ...row, destinationId: "b" }])).not.toBe(seen)
  })
})
