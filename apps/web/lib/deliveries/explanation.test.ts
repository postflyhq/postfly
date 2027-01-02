import { readFileSync } from "node:fs"

import { describe, expect, test } from "vitest"

import { askedWords, CONFIDENCE_WORDS } from "./explanation"

const document = JSON.parse(
  readFileSync(new URL("../api/openapi.json", import.meta.url), "utf8")
) as { components: { schemas: Record<string, { enum: string[] }> } }

describe("the words of an explanation", () => {
  test("say every confidence of the API, each in words of its own", () => {
    const confidences = document.components.schemas.ExplanationConfidence!.enum

    expect(Object.keys(CONFIDENCE_WORDS).sort()).toEqual([...confidences].sort())
    expect(new Set(Object.values(CONFIDENCE_WORDS)).size).toBe(confidences.length)
  })

  test("say whether the model was asked now or the answer was kept", () => {
    expect(askedWords({ cached: false, attemptCount: 1 })).toBe("Asked after 1 attempt, at")
    expect(askedWords({ cached: false, attemptCount: 3 })).toBe("Asked after 3 attempts, at")
    expect(askedWords({ cached: true, attemptCount: 3 })).toBe(
      "Kept from a question after 3 attempts, at"
    )
  })
})
