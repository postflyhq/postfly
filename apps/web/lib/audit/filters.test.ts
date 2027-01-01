import { describe, expect, test } from "vitest"

import document from "../api/openapi.json"
import {
  AUDIT_PAGE_SIZE,
  auditFiltersIn,
  auditQueryOf,
  auditSearchOf,
  isAuditNarrowed,
  NO_AUDIT_FILTERS,
} from "./filters"

const read = (search: string) => auditFiltersIn(new URLSearchParams(search))
const NOON = Date.parse("2026-03-01T12:00:00Z")

describe("the filters of the audit log in an address", () => {
  test("are none for an address without a query string", () => {
    expect(read("")).toEqual(NO_AUDIT_FILTERS)
    expect(read("?actorType=&action=&result=&range=")).toEqual(NO_AUDIT_FILTERS)
  })

  test("are who did it, what, what came of it and how far back", () => {
    expect(read("?actorType=api_key&action=source.delete&result=denied&range=24h")).toEqual({
      actorType: "api_key",
      action: "source.delete",
      result: "denied",
      range: "24h",
    })
  })

  test("take the values of the API as they are, for the API to judge", () => {
    expect(read("?actorType=robot&result=maybe")).toEqual({
      ...NO_AUDIT_FILTERS,
      actorType: "robot",
      result: "maybe",
    })
  })

  test("know no range of their own", () => {
    expect(read("?range=forever").range).toBeNull()
  })

  test("go back into the address as they were read", () => {
    const search = "?actorType=user&action=event.replay&result=ok&range=1h"
    expect(auditSearchOf(read(search))).toBe(search)
    expect(auditSearchOf(NO_AUDIT_FILTERS)).toBe("")
    expect(isAuditNarrowed(NO_AUDIT_FILTERS)).toBe(false)
    expect(isAuditNarrowed(read("?result=error"))).toBe(true)
  })
})

describe("the question to the API", () => {
  test("is the newest page of everything without filters", () => {
    expect(auditQueryOf(NO_AUDIT_FILTERS, NOON, null)).toEqual({ limit: AUDIT_PAGE_SIZE })
  })

  test("names the filters, the start of the range and the cursor", () => {
    expect(
      auditQueryOf(read("?actorType=api_key&action=read&result=denied&range=1h"), NOON, "c1")
    ).toEqual({
      actorType: "api_key",
      action: "read",
      result: "denied",
      from: "2026-03-01T11:00:00.000Z",
      cursor: "c1",
      limit: AUDIT_PAGE_SIZE,
    })
  })

  test("asks for no more than the API gives, and for parameters that it takes", () => {
    const list = document.paths["/api/audit-log"].get
    const names = list.parameters.map((parameter) => parameter.name)
    const query = auditQueryOf(read("?actorType=user&action=read&result=ok&range=7d"), NOON, "c")

    expect(names).toEqual(expect.arrayContaining(Object.keys(query)))
    const limit = list.parameters.find((parameter) => parameter.name === "limit")
    expect(AUDIT_PAGE_SIZE).toBeLessThanOrEqual(limit?.schema.maximum ?? 0)
  })
})
