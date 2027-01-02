import { readFileSync } from "node:fs"

import { describe, expect, test } from "vitest"

import {
  bodyWords,
  NEVER_SENT,
  OLLAMA_COMMANDS,
  OLLAMA_OVERRIDE,
  OLLAMA_SETTINGS,
  PROVIDER_NAMES,
  requestsOf,
  sentOf,
  tokensOf,
  usageOf,
} from "./ai"

const GUIDE = readFileSync(new URL("../../../../docs/ai.md", import.meta.url), "utf8")

/** The code blocks of the guide, each without its fences. */
const BLOCKS = [...GUIDE.matchAll(/^```\w*\n([\s\S]*?)\n```$/gm)].map(([, block]) => block)

describe("the providers", () => {
  test("are those of the API, each with its name", () => {
    const document = JSON.parse(
      readFileSync(new URL("../api/openapi.json", import.meta.url), "utf8")
    ) as { components: { schemas: { AiProvider: { enum: string[] } } } }

    expect(Object.keys(PROVIDER_NAMES).sort()).toEqual(
      [...document.components.schemas.AiProvider.enum].sort()
    )
    expect(GUIDE).toContain(`\n### ${PROVIDER_NAMES.openai}\n`)
    expect(GUIDE).toContain(`\n### ${PROVIDER_NAMES.anthropic}\n`)
  })
})

describe("Ollama next to Postfly", () => {
  test("is as the guide runs it, word for word", () => {
    expect(BLOCKS).toContain(OLLAMA_OVERRIDE)
    expect(BLOCKS).toContain(OLLAMA_SETTINGS)
    expect(BLOCKS).toContain(OLLAMA_COMMANDS)
  })

  test("downloads the model that Postfly asks for", () => {
    const model = /^POSTFLY_AI_MODEL=(.+)$/m.exec(OLLAMA_SETTINGS)?.[1]

    expect(model).toBeTruthy()
    expect(OLLAMA_COMMANDS.split("\n")).toContain(`docker compose exec ollama ollama pull ${model}`)
  })
})

describe("what goes to the model", () => {
  test("is the shape of a body unless the values go, in the words of the guide", () => {
    const flat = GUIDE.replace(/\s+/g, " ")

    expect(bodyWords({ includeValues: false })).toContain("the type of its values, and no value")
    expect(bodyWords({ includeValues: true })).toMatch(/^The values of a body, masked:/)
    expect(flat).toContain("a text is cut at 200 characters")
    expect(bodyWords({ includeValues: true })).toContain("a text is cut at 200 characters")
    expect(flat).toContain("The headers go with their values, masked alike.")
    expect(NEVER_SENT).toContain("the path and the query string of a webhook")
  })
})

describe("the numbers of the page", () => {
  test("count the requests of today against the daily limit", () => {
    expect(usageOf({ requestsToday: 12, dailyLimit: 500 })).toBe("12 of 500")
    expect(usageOf({ requestsToday: 0, dailyLimit: null })).toBe("0")
  })

  test("say the tokens that the provider counted, and nothing for none", () => {
    expect(tokensOf({ inputTokens: 23, outputTokens: 5 })).toBe("23 in, 5 out")
    expect(tokensOf({ inputTokens: 23, outputTokens: null })).toBe("23 in")
    expect(tokensOf({ inputTokens: null, outputTokens: null })).toBeNull()
  })

  test("say why a test took a second request", () => {
    expect(requestsOf(1)).toBe("1 request")
    expect(requestsOf(2)).toMatch(/^2 requests: the first answer could not be used/)
  })
})

describe("what went to the model", () => {
  const sent = (user: string) => ({ prompt: "filter-suggestion.v1", system: "You suggest…", user })

  test("has the instructions once, and each message that went", () => {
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
