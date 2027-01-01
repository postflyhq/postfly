import { describe, expect, test } from "vitest"

import document from "../api/openapi.json"
import {
  ACTIONS,
  actionLabel,
  ACTORS,
  actorOf,
  type AuditEntry,
  deliveryNumberOf,
  RESULTS,
  resultLabel,
  targetLabel,
  targetPath,
} from "./entries"

const EVENT = "019b1f6a-5e00-7b20-9c3d-4e5f6a7b8c9d"
const DELIVERY = "019b1f6b-7f00-7a10-8b2c-3d4e5f6a7b8c"

const entry: AuditEntry = {
  id: "019b1f6d-02aa-7e61-8c0f-1a2b3c4d5e6f",
  at: "2026-01-31T12:00:00Z",
  actorType: "api_key",
  actorId: "019b1f6c-11aa-7c20-9d0e-0a1b2c3d4e5f",
  actorLabel: "pf_Ab12Cd34",
  action: "delivery.retry",
  targetType: "delivery",
  targetId: DELIVERY,
  result: "ok",
  details: { eventId: EVENT },
}

describe("the words of the audit log", () => {
  test("are there for every action, actor and result of the API, in its order", () => {
    const schemas = document.components.schemas
    expect(Object.keys(ACTIONS)).toEqual(schemas.AuditAction.enum)
    expect(ACTORS.map((actor) => actor.value)).toEqual(schemas.AuditActorType.enum)
    expect(RESULTS.map((result) => result.value)).toEqual(schemas.AuditResult.enum)
  })

  test("leave what the app does not know yet as the API has it", () => {
    expect(actionLabel("delivery.retry")).toBe("Retry a delivery")
    expect(actionLabel("source.fly")).toBe("source.fly")
    expect(resultLabel("denied")).toBe("Refused")
    expect(resultLabel("maybe")).toBe("maybe")
  })
})

describe("who did it", () => {
  test("is a user by the address, a key or an agent by its prefix, or Postfly", () => {
    expect(actorOf({ actorType: "user", actorLabel: "admin@example.test" })).toBe(
      "admin@example.test"
    )
    expect(actorOf(entry)).toBe("API key pf_Ab12Cd34")
    expect(actorOf({ actorType: "mcp", actorLabel: "pf_Ab12Cd34" })).toBe(
      "AI agent, key pf_Ab12Cd34"
    )
    expect(actorOf({ actorType: "system", actorLabel: null })).toBe("Postfly")
  })

  test("is nobody for a sign-in with an address that no account has", () => {
    expect(actorOf({ actorType: "user", actorLabel: null })).toBe("An unknown address")
  })
})

describe("the thing of an entry", () => {
  test("is called by its kind and the start of its id", () => {
    expect(targetLabel(entry)).toBe("Delivery 019b1f6b…7b8c")
    expect(targetLabel({ targetType: null, targetId: null })).toBeNull()
    expect(targetLabel({ targetType: "source", targetId: null })).toBeNull()
  })

  test("leads to its page, and a delivery to the page of its event", () => {
    expect(targetPath(entry)).toBe(`/events/view?id=${EVENT}`)
    expect(targetPath({ ...entry, details: {} })).toBeNull()
    expect(targetPath({ ...entry, targetType: "source", targetId: EVENT })).toBe(
      `/sources/view?id=${EVENT}`
    )
    expect(targetPath({ ...entry, targetType: "event", targetId: EVENT })).toBe(
      `/events/view?id=${EVENT}`
    )
    expect(targetPath({ ...entry, targetType: "api_key" })).toBe("/settings#api-keys")
    expect(targetPath({ ...entry, targetType: "user" })).toBeNull()
    expect(targetPath({ ...entry, targetType: null, targetId: null })).toBeNull()
  })
})

describe("the delivery of an entry", () => {
  test("is called by its number among the deliveries of the event", () => {
    const numbers = new Map([[DELIVERY, 2]])

    expect(deliveryNumberOf(entry, numbers)).toBe(2)
    expect(deliveryNumberOf(entry, new Map())).toBeNull()
    expect(deliveryNumberOf({ targetType: "event", targetId: DELIVERY }, numbers)).toBeNull()
  })
})
