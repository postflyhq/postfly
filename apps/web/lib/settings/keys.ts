import type { components } from "../api/schema"

export type ApiKey = components["schemas"]["KeyView"]

/** What a key may do: `read`, `write`. */
export type Scope = components["schemas"]["ApiKeyScope"]

/** A choice of the form of a new key: what the key may do, and the scopes that this takes. */
export interface Access {
  value: string
  label: string
  description: string
  scopes: readonly Scope[]
}

const READ_ONLY: Access = {
  value: "read",
  label: "Read only",
  description: "It can look at everything and change nothing.",
  scopes: ["read"],
}

/** What a new key may do, as the form offers it: look, or look and change. */
export const ACCESS: readonly Access[] = [
  READ_ONLY,
  {
    value: "write",
    label: "Read and write",
    description: "It can also create, change and delete, and send events again.",
    scopes: ["read", "write"],
  },
]

/** What the form offers first: a key that changes nothing, as the API makes one by default. */
export const DEFAULT_ACCESS = READ_ONLY.value

/** The scopes of a choice of the form. A value that is no choice gives a key that only reads. */
export function scopesOf(value: string): Scope[] {
  return [...(ACCESS.find((access) => access.value === value) ?? READ_ONLY).scopes]
}

/** What a key may do, in the words of the list. */
export function accessOf(key: ApiKey): string {
  const reads = key.scopes.includes("read")
  const writes = key.scopes.includes("write")
  if (reads && writes) {
    return "Read and write"
  }
  return writes ? "Write only" : "Read only"
}

/** Whether a key was revoked, and so lets nobody in any more. */
export const isRevoked = (key: ApiKey) => key.revokedAt !== null

/** The start of a key, as the list shows it: what the API keeps of it, and that more follows. */
export const startOf = (key: ApiKey) => `${key.prefix}…`

/** The header that a program sends a key in. */
export const headerOf = (key: string) => `Authorization: Bearer ${key}`

/** What a revocation did, in the words of the page. */
export const revokedMessage = (key: ApiKey) => `${key.name} is revoked.`
