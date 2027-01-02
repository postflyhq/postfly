import type { components } from "../api/schema"

type AiStatus = components["schemas"]["AiStatusView"]
type AiProvider = components["schemas"]["AiProvider"]
type AiTest = components["schemas"]["AiTestView"]
type Disclosure = components["schemas"]["AiDisclosure"]

/** The providers, by the names that they give themselves. */
export const PROVIDER_NAMES: Record<AiProvider, string> = {
  openai: "OpenAI",
  anthropic: "Anthropic",
}

/**
 * What goes to the model of a webhook by the settings, in plain words: its shape, or its values
 * masked, and the places whose values never go. What never goes at all is said beside it.
 */
export function bodyWords(status: Pick<AiStatus, "includeValues">): string {
  return status.includeValues
    ? "The values of a body, masked: addresses of email, phone numbers, numbers of cards, IBANs, JWTs and keys are replaced with a word, and a text is cut at 200 characters. The headers go with their values, masked alike."
    : "The shape of a body: the paths of its JSON, each with the type of its values, and no value. The headers go by their names."
}

/** What never goes to the model, whatever the settings are. */
export const NEVER_SENT =
  "Never a secret of a source or of a destination, a header that carries a secret, or the path and the query string of a webhook."

/** How many requests went to the model today, of how many may go: `12 of 500`. */
export function usageOf(status: Pick<AiStatus, "requestsToday" | "dailyLimit">): string {
  return status.dailyLimit === null
    ? String(status.requestsToday)
    : `${status.requestsToday} of ${status.dailyLimit}`
}

/** How many tokens a test had, as far as the provider said: `23 in, 5 out`, or `null`. */
export function tokensOf({
  inputTokens,
  outputTokens,
}: Pick<AiTest, "inputTokens" | "outputTokens">): string | null {
  const parts = [
    inputTokens === null ? null : `${inputTokens} in`,
    outputTokens === null ? null : `${outputTokens} out`,
  ].filter((part) => part !== null)
  return parts.length === 0 ? null : parts.join(", ")
}

/** How many requests a test took: a second one when the first answer could not be used. */
export function requestsOf(requests: number): string {
  return requests === 1
    ? "1 request"
    : `${requests} requests: the first answer could not be used, so the model was asked again`
}

/**
 * What went to the model for an answer, as its disclosure shows it: the instructions, which are
 * the same for every prompt of a question, and the messages, the one that asked again after it.
 */
export function sentOf(sent: readonly Disclosure[]) {
  return {
    prompt: sent[0]?.prompt ?? "",
    system: sent[0]?.system ?? "",
    messages: sent.map((prompt, index) => ({
      label: index === 0 ? "The message" : "The message that asked again",
      text: prompt.user,
    })),
  }
}

/**
 * Ollama next to Postfly, in the Compose project of Postfly, as the guide to the AI features
 * runs it: these are code blocks of `docs/ai.md`, word for word (`ai.test.ts`).
 */
export const OLLAMA_OVERRIDE = `services:
  ollama:
    image: ollama/ollama
    restart: unless-stopped
    volumes:
      - ollama:/root/.ollama

volumes:
  ollama:`

/** The settings that point Postfly at the Ollama of `OLLAMA_OVERRIDE`. */
export const OLLAMA_SETTINGS = `POSTFLY_AI_ENABLED=true
POSTFLY_AI_PROVIDER=openai
POSTFLY_AI_BASE_URL=http://ollama:11434/v1
POSTFLY_AI_MODEL=qwen2.5:1.5b`

/** What starts both, and downloads the model of `OLLAMA_SETTINGS`. */
export const OLLAMA_COMMANDS = `docker compose up -d
docker compose exec ollama ollama pull qwen2.5:1.5b`
