import { readFileSync } from "node:fs"

import { describe, expect, test } from "vitest"

import type { components } from "@/lib/api/schema"

import { ACK_WORDS, ackOf } from "./acks"

type Attempt = components["schemas"]["AttemptView"]

const attempt = (some: Partial<Attempt>): Attempt => ({
  id: "a",
  attemptNumber: 1,
  attemptedAt: "2026-12-17T18:42:07Z",
  statusCode: 202,
  durationMs: 10,
  responseHeaders: null,
  responseSnippet: null,
  error: null,
  ackStatus: null,
  ackedAt: null,
  ackMessage: null,
  ...some,
})

describe("the results of an acknowledgement", () => {
  const document = JSON.parse(
    readFileSync(new URL("../api/openapi.json", import.meta.url), "utf8")
  ) as { components: { schemas: { AckStatus: { enum: string[] } } } }

  test("are those of the API, each with words of its own", () => {
    expect(Object.keys(ACK_WORDS).sort()).toEqual(
      [...document.components.schemas.AckStatus.enum].sort()
    )
    expect(new Set(Object.values(ACK_WORDS)).size).toBe(Object.keys(ACK_WORDS).length)
  })
})

describe("the acknowledgement of an attempt", () => {
  test("is there only when it came, or its time ran out", () => {
    expect(ackOf(attempt({}))).toBeNull()
    expect(ackOf(attempt({ statusCode: 200 }))).toBeNull()
  })

  test("says what came of the work, when, and what the destination said", () => {
    expect(
      ackOf(
        attempt({
          ackStatus: "failed",
          ackedAt: "2026-12-17T18:52:07Z",
          ackMessage: "The model did not answer.",
        })
      )
    ).toEqual({
      words: "The work failed",
      at: "2026-12-17T18:52:07Z",
      message: "The model did not answer.",
    })
  })

  test("of a time that ran out has no message", () => {
    expect(ackOf(attempt({ ackStatus: "expired", ackedAt: "2026-12-17T19:12:07Z" }))).toEqual({
      words: "None came in time",
      at: "2026-12-17T19:12:07Z",
      message: null,
    })
  })

  test("with a result that the web app does not know has the words of the API", () => {
    const later = attempt({
      // @ts-expect-error A result of a later version of Postfly.
      ackStatus: "withdrawn",
      ackedAt: "2026-12-17T19:12:07Z",
    })
    expect(ackOf(later)?.words).toBe("withdrawn")
  })
})
