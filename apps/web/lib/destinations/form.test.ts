import { readFileSync } from "node:fs"

import { describe, expect, test } from "vitest"

import document from "../api/openapi.json"
import type { components } from "../api/schema"
import {
  ACK_TIMEOUT_SECONDS,
  addHeader,
  changeAdded,
  changeKnown,
  changesNothing,
  DESTINATION_FIELDS,
  type DestinationForm,
  destinationChange,
  dropAdded,
  formOf,
  hasPlace,
  headersOf,
  MAX_CONCURRENCY,
  namedTwice,
  NEW_DESTINATION,
  newDestination,
  TIMEOUT_MS,
  twiceMessage,
} from "./form"

type Destination = components["schemas"]["DestinationView"]

const destination = (more: Partial<Destination> = {}): Destination => ({
  id: "0193a6b2-7c1e-7000-8000-1a2b3c4d5e6f",
  name: "Billing",
  url: "https://billing.example.test/hooks",
  headerNames: [],
  signingSecretSet: false,
  signingSecretHint: null,
  timeoutMs: 10_000,
  maxConcurrency: 5,
  rateLimitPerMinute: null,
  asyncAck: false,
  ackTimeoutSeconds: 1800,
  paused: false,
  createdAt: "2026-12-17T10:00:00Z",
  updatedAt: "2026-12-17T10:00:00Z",
  ...more,
})

const typed = (more: Partial<DestinationForm>): DestinationForm => ({
  ...NEW_DESTINATION,
  ...more,
})

describe("the fields that the form has a place for", () => {
  test("are those that the API takes for a destination, new or changed", () => {
    const { NewDestination, DestinationChange } = document.components.schemas

    expect([...DESTINATION_FIELDS].sort()).toEqual(Object.keys(NewDestination.properties).sort())
    expect([...DESTINATION_FIELDS].sort()).toEqual(Object.keys(DestinationChange.properties).sort())
  })

  const acknowledgesLater = typed({ asyncAck: true })

  test("are all there in the form of a new destination that acknowledges later", () => {
    for (const field of DESTINATION_FIELDS) {
      expect(hasPlace(field, acknowledgesLater, true), field).toBe(true)
    }
  })

  test("are there in the settings, but for the pause, which has buttons of its own", () => {
    expect(DESTINATION_FIELDS.filter((field) => hasPlace(field, acknowledgesLater, false))).toEqual(
      [
        "name",
        "url",
        "headers",
        "signingSecret",
        "timeoutMs",
        "maxConcurrency",
        "rateLimitPerMinute",
        "asyncAck",
        "ackTimeoutSeconds",
      ]
    )
  })

  test("have the time to acknowledge while the destination acknowledges later, and only then", () => {
    expect(hasPlace("ackTimeoutSeconds", NEW_DESTINATION, true)).toBe(false)
    expect(hasPlace("ackTimeoutSeconds", NEW_DESTINATION, false)).toBe(false)
    expect(hasPlace("asyncAck", NEW_DESTINATION, false)).toBe(true)
  })

  test("are told from a field that the form does not have, and from none", () => {
    expect(hasPlace("connectionIds", acknowledgesLater, true)).toBe(false)
    expect(hasPlace(undefined, acknowledgesLater, true)).toBe(false)
  })
})

describe("a new destination", () => {
  test("gets from Postfly what the backend gives it", () => {
    const java = readFileSync(
      new URL(
        "../../../../backend/src/main/java/org/postfly/destinations/Destination.java",
        import.meta.url
      ),
      "utf8"
    )

    const number = (field: string) =>
      Number(new RegExp(`private int ${field} = ([\\d_]+);`).exec(java)?.[1]?.replaceAll("_", ""))

    expect(number("timeoutMs")).toBe(TIMEOUT_MS)
    expect(number("maxConcurrency")).toBe(MAX_CONCURRENCY)
    expect(number("ackTimeoutSeconds")).toBe(ACK_TIMEOUT_SECONDS)
    expect(java).toMatch(/private boolean asyncAck;/)
    // No limit a minute: the field is a number that can be null, and starts as null.
    expect(java).toMatch(/private Integer rateLimitPerMinute;/)
  })

  test("starts with nothing but a destination that is not paused", () => {
    expect(NEW_DESTINATION).toEqual({
      name: "",
      url: "",
      timeout: "",
      concurrency: "",
      rateLimit: "",
      asyncAck: false,
      ackTimeout: "",
      signingSecret: "",
      unsigned: false,
      known: [],
      added: [],
      noHeaders: false,
      paused: false,
    })
  })

  test("is sent with what was typed, and leaves the rest to Postfly", () => {
    expect(newDestination(typed({ name: " Billing ", url: "billing" }))).toEqual({
      name: " Billing ",
      url: "billing",
      asyncAck: false,
      paused: false,
    })
  })

  test("is sent with every setting that was typed", () => {
    const form = addHeader(typed({ name: "Billing", url: "https://b.example.test" }), 1)

    expect(
      newDestination({
        ...changeAdded(form, 1, { name: "X-Api-Key", value: "k3y" }),
        signingSecret: "s3cret",
        timeout: "2500",
        concurrency: "20",
        rateLimit: "60",
        asyncAck: true,
        ackTimeout: "600",
        paused: true,
      })
    ).toEqual({
      name: "Billing",
      url: "https://b.example.test",
      headers: { "X-Api-Key": "k3y" },
      signingSecret: "s3cret",
      timeoutMs: 2500,
      maxConcurrency: 20,
      rateLimitPerMinute: 60,
      asyncAck: true,
      ackTimeoutSeconds: 600,
      paused: true,
    })
  })

  test("sends a number that is none as it was typed, for the API to refuse", () => {
    expect(
      newDestination(
        typed({ timeout: "soon", concurrency: "1.5", rateLimit: "often", ackTimeout: "later" })
      )
    ).toMatchObject({
      timeoutMs: "soon",
      maxConcurrency: "1.5",
      rateLimitPerMinute: "often",
      ackTimeoutSeconds: "later",
    })
  })
})

describe("the form of a destination that there is", () => {
  test("has what the destination has, and no secret and no value of a header", () => {
    const form = formOf(
      destination({
        headerNames: ["X-Api-Key", "X-Team"],
        signingSecretSet: true,
        signingSecretHint: "cret",
        timeoutMs: 2500,
        maxConcurrency: 20,
        rateLimitPerMinute: 60,
        asyncAck: true,
        ackTimeoutSeconds: 600,
        paused: true,
      })
    )

    expect(form).toEqual({
      name: "Billing",
      url: "https://billing.example.test/hooks",
      timeout: "2500",
      concurrency: "20",
      rateLimit: "60",
      asyncAck: true,
      ackTimeout: "600",
      signingSecret: "",
      unsigned: false,
      known: [
        { name: "X-Api-Key", value: "", removed: false },
        { name: "X-Team", value: "", removed: false },
      ],
      added: [],
      noHeaders: false,
      paused: true,
    })
  })

  test("has nothing for a limit a minute that the destination does not have", () => {
    expect(formOf(destination()).rateLimit).toBe("")
  })

  test("has no headers when the API cannot read them", () => {
    expect(formOf(destination({ headerNames: null })).known).toEqual([])
  })
})

describe("the headers of the form", () => {
  test("are added a row at a time, and taken out again by the row", () => {
    const two = addHeader(addHeader(NEW_DESTINATION, 1), 2)
    const filled = changeAdded(changeAdded(two, 2, { name: "X-B" }), 1, { name: "X-A" })

    expect(filled.added).toEqual([
      { key: 1, name: "X-A", value: "" },
      { key: 2, name: "X-B", value: "" },
    ])
    expect(changeAdded(filled, 2, { value: "b" }).added[1]).toEqual({
      key: 2,
      name: "X-B",
      value: "b",
    })
    expect(dropAdded(filled, 1).added).toEqual([{ key: 2, name: "X-B", value: "" }])
    // The form that was there stays as it was.
    expect(two.added).toEqual([
      { key: 1, name: "", value: "" },
      { key: 2, name: "", value: "" },
    ])
  })

  test("of the destination get a new value, or are taken away, each by itself", () => {
    const form = formOf(destination({ headerNames: ["X-A", "X-B"] }))

    expect(changeKnown(form, "X-B", { value: "new" }).known).toEqual([
      { name: "X-A", value: "", removed: false },
      { name: "X-B", value: "new", removed: false },
    ])
    expect(changeKnown(form, "X-A", { removed: true }).known[0]).toEqual({
      name: "X-A",
      value: "",
      removed: true,
    })
  })

  test("change nothing while nothing was typed for them", () => {
    const form = addHeader(formOf(destination({ headerNames: ["X-A"] })), 1)

    expect(headersOf(form)).toBeUndefined()
  })

  test("name the ones that change and no others: a value sets one, null takes it away", () => {
    let form = addHeader(formOf(destination({ headerNames: ["X-A", "X-B", "X-C"] })), 1)
    form = changeKnown(form, "X-A", { removed: true })
    form = changeKnown(form, "X-B", { value: "new" })
    form = changeAdded(form, 1, { name: "X-D", value: "d" })

    expect(headersOf(form)).toEqual({ "X-A": null, "X-B": "new", "X-D": "d" })
  })

  test("take away a header that was given a new value too, if it is taken away", () => {
    const form = changeKnown(formOf(destination({ headerNames: ["X-A"] })), "X-A", {
      value: "typed",
      removed: true,
    })

    expect(headersOf(form)).toEqual({ "X-A": null })
  })

  test("send a header as it was typed, without a name or without a value, for the API", () => {
    let form = addHeader(addHeader(NEW_DESTINATION, 1), 2)
    form = changeAdded(form, 1, { name: "X-Empty" })
    form = changeAdded(form, 2, { value: "nameless" })

    expect(headersOf(form)).toEqual({ "X-Empty": "", "": "nameless" })
  })

  test("are all taken away for a destination whose headers cannot be read", () => {
    expect(headersOf({ ...NEW_DESTINATION, noHeaders: true })).toBeNull()
  })

  test("say which name the form gives two headers, as it was typed", () => {
    let form = addHeader(addHeader(formOf(destination({ headerNames: ["X-A"] })), 1), 2)
    form = changeAdded(form, 1, { name: "X-B", value: "1" })

    expect(namedTwice(form)).toBeUndefined()
    expect(namedTwice(changeAdded(form, 2, { name: "X-B", value: "2" }))).toBe("X-B")
    // A header of the destination that is taken away, and added again under its name.
    const again = changeAdded(changeKnown(form, "X-A", { removed: true }), 2, {
      name: "X-A",
      value: "2",
    })
    expect(namedTwice(again)).toBe("X-A")
    // One that keeps its value is not named: the added one replaces it where it stands.
    expect(namedTwice(changeAdded(form, 2, { name: "X-A", value: "2" }))).toBeUndefined()
    // Another case is another name for JSON. The API refuses it.
    expect(namedTwice(changeAdded(form, 2, { name: "x-b", value: "2" }))).toBeUndefined()
    // Rows with nothing in them are not there.
    expect(namedTwice(addHeader(addHeader(NEW_DESTINATION, 1), 2))).toBeUndefined()
  })

  test("are said to be named twice in whole sentences", () => {
    expect(twiceMessage("X-B")).toBe(
      "Two of the headers are named X-B. Give each header a name of its own."
    )
    expect(twiceMessage("")).toBe(
      "Two of the headers have no name. Give each header a name of its own."
    )
  })
})

describe("a change of a destination", () => {
  const before = destination({
    headerNames: ["X-A"],
    signingSecretSet: true,
    signingSecretHint: "cret",
  })
  const form = formOf(before)

  test("names nothing while the form is what the destination is", () => {
    expect(destinationChange(form, before)).toEqual({})
    expect(changesNothing(destinationChange(form, before))).toBe(true)
  })

  test("names the fields that were changed, and no others", () => {
    expect(destinationChange({ ...form, name: "Payments" }, before)).toEqual({ name: "Payments" })
    expect(destinationChange({ ...form, url: "https://p.example.test" }, before)).toEqual({
      url: "https://p.example.test",
    })
    expect(destinationChange({ ...form, timeout: "2500" }, before)).toEqual({ timeoutMs: 2500 })
    expect(destinationChange({ ...form, concurrency: "20" }, before)).toEqual({
      maxConcurrency: 20,
    })
    expect(destinationChange({ ...form, rateLimit: "60" }, before)).toEqual({
      rateLimitPerMinute: 60,
    })
    expect(destinationChange({ ...form, asyncAck: true }, before)).toEqual({ asyncAck: true })
    expect(destinationChange({ ...form, ackTimeout: "600" }, before)).toEqual({
      ackTimeoutSeconds: 600,
    })
    expect(changesNothing(destinationChange({ ...form, name: "Payments" }, before))).toBe(false)
  })

  test("sends a number that was emptied or is none as it was typed, for the API to refuse", () => {
    expect(destinationChange({ ...form, timeout: "" }, before)).toEqual({ timeoutMs: "" })
    expect(destinationChange({ ...form, concurrency: "many" }, before)).toEqual({
      maxConcurrency: "many",
    })
    expect(destinationChange({ ...form, rateLimit: "often" }, before)).toEqual({
      rateLimitPerMinute: "often",
    })
    expect(destinationChange({ ...form, ackTimeout: "" }, before)).toEqual({
      ackTimeoutSeconds: "",
    })
  })

  test("stops the acknowledgement later and keeps the time for it", () => {
    const later = destination({ asyncAck: true, ackTimeoutSeconds: 600 })

    expect(destinationChange({ ...formOf(later), asyncAck: false }, later)).toEqual({
      asyncAck: false,
    })
  })

  test("takes the limit a minute away when it was emptied", () => {
    const limited = destination({ rateLimitPerMinute: 60 })

    expect(destinationChange({ ...formOf(limited), rateLimit: "" }, limited)).toEqual({
      rateLimitPerMinute: null,
    })
  })

  test("sends a name and a URL that were emptied, for the API to refuse", () => {
    expect(destinationChange({ ...form, name: "", url: "" }, before)).toEqual({ name: "", url: "" })
  })

  test("leaves the signing secret alone unless one was typed or it is taken away", () => {
    expect(destinationChange({ ...form, signingSecret: "n3w" }, before)).toEqual({
      signingSecret: "n3w",
    })
    expect(destinationChange({ ...form, unsigned: true }, before)).toEqual({ signingSecret: null })
    // A secret that was typed is the new one, whatever else was chosen.
    expect(destinationChange({ ...form, unsigned: true, signingSecret: "n3w" }, before)).toEqual({
      signingSecret: "n3w",
    })
  })

  test("does not take away a signing secret that the destination does not have", () => {
    const unsigned = destination()

    expect(destinationChange({ ...formOf(unsigned), unsigned: true }, unsigned)).toEqual({})
  })

  test("names the headers that change, and no others", () => {
    const changed = changeKnown(form, "X-A", { value: "new" })

    expect(destinationChange(changed, before)).toEqual({ headers: { "X-A": "new" } })
  })

  test("takes every header away when the form says so", () => {
    const unreadable = destination({ headerNames: null })

    expect(destinationChange({ ...formOf(unreadable), noHeaders: true }, unreadable)).toEqual({
      headers: null,
    })
  })

  test("does not name whether the destination is paused", () => {
    expect(destinationChange({ ...form, paused: true }, before)).toEqual({})
  })

  test("goes by the destination as it was when the form was opened", () => {
    // Somebody renamed the destination meanwhile. The form changed only its URL.
    const opened = destination({ name: "Billing" })
    const edited = { ...formOf(opened), url: "https://p.example.test" }

    expect(destinationChange(edited, opened)).toEqual({ url: "https://p.example.test" })
  })
})
