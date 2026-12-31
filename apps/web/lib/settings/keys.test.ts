import { describe, expect, test } from "vitest"

import document from "../api/openapi.json"
import {
  ACCESS,
  accessOf,
  type ApiKey,
  DEFAULT_ACCESS,
  headerOf,
  isRevoked,
  revokedMessage,
  scopesOf,
  startOf,
} from "./keys"

const key: ApiKey = {
  id: "019b1f6c-9d3e-7a10-b2c4-5d6e7f8091a2",
  name: "deploy script",
  prefix: "pf_Hx4pWq7d",
  scopes: ["read"],
  createdAt: "2026-03-01T09:00:00Z",
  lastUsedAt: null,
  revokedAt: null,
}

describe("an API key", () => {
  test("is revoked once the API says when", () => {
    expect(isRevoked(key)).toBe(false)
    expect(isRevoked({ ...key, revokedAt: "2026-03-02T09:00:00Z" })).toBe(true)
  })

  test("is shown by its start, which goes on", () => {
    expect(startOf(key)).toBe("pf_Hx4pWq7d…")
  })

  test("goes in the header of the requests of a program", () => {
    expect(headerOf("pf_secret")).toBe("Authorization: Bearer pf_secret")
  })

  test("is called by its name when it is revoked", () => {
    expect(revokedMessage(key)).toBe("deploy script is revoked.")
  })
})

describe("what a key may do", () => {
  test("is said in the words of the list", () => {
    expect(accessOf(key)).toBe("Read only")
    expect(accessOf({ ...key, scopes: ["read", "write"] })).toBe("Read and write")
    expect(accessOf({ ...key, scopes: ["write"] })).toBe("Write only")
  })

  test("is chosen as read only first, which is what the API makes without a choice", () => {
    expect(scopesOf(DEFAULT_ACCESS)).toEqual(
      document.components.schemas.NewKey.properties.scopes.default
    )
  })

  test("gives each choice its scopes, and no scope that the API does not have", () => {
    expect(ACCESS.map((access) => [access.value, scopesOf(access.value)])).toEqual([
      ["read", ["read"]],
      ["write", ["read", "write"]],
    ])
    const scopes: readonly string[] = document.components.schemas.ApiKeyScope.enum
    for (const access of ACCESS) {
      expect(access.scopes.every((scope) => scopes.includes(scope))).toBe(true)
      expect(access.description).toMatch(/\.$/)
    }
  })

  test("is the first choice for a value that is none", () => {
    expect(scopesOf("admin")).toEqual(["read"])
  })
})
