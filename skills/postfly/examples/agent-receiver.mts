// A receiver that hands Postfly's deliveries to an AI agent, in TypeScript for Node.js 24 or
// later, with nothing but Node.js itself:
//
//   POSTFLY_SIGNING_SECRET=<the signing secret of the destination> \
//   POSTFLY_URL=<the public URL of Postfly> \
//   AGENT_COMMAND='claude -p "Triage the GitHub issue of this webhook."' \
//   node agent-receiver.mts
//
// It is for a destination that acknowledges later. It checks that each request comes from
// Postfly (Postfly-Signature), takes the delivery at once with 202, and runs AGENT_COMMAND with
// the body on its standard input. When the command is done, it acknowledges the delivery:
// succeeded, with the last line that the command wrote, or failed, to be tried again. The agent
// works on a delivery once, however often Postfly sends it (Postfly-Delivery-Id), and a replay,
// which is a delivery of its own, runs it again. What it rests on:
// https://postfly.org/docs/deliveries#acknowledging-later
// https://postfly.org/docs/deliveries#checking-that-a-request-comes-from-postfly
import { spawn } from "node:child_process"
import { createHmac, timingSafeEqual } from "node:crypto"
import { createServer, type ServerResponse } from "node:http"

/** How old a signature may be, in seconds. A request that was recorded cannot be sent later. */
const MAX_AGE_SECONDS = 300

/** The longest message of an acknowledgement, in characters. */
const MESSAGE_MAX = 500

/**
 * Whether Postfly signed this body. The header is `t=<seconds>,v1=<hex>`: `v1` is the
 * HMAC-SHA256, in lower-case hex, of `t` as it stands in the header, a dot, and the bytes of the
 * body as they arrived, with the signing secret of the destination as the key.
 */
export function isFromPostfly(
  secret: string,
  header: string | undefined,
  body: Buffer,
  nowSeconds = Date.now() / 1000
): boolean {
  const parts = new Map<string, string>()
  for (const part of (header ?? "").split(",")) {
    const at = part.indexOf("=")
    if (at > 0) parts.set(part.slice(0, at), part.slice(at + 1))
  }
  const t = parts.get("t") ?? ""
  if (!/^[0-9]{1,15}$/.test(t)) return false

  const expected = Buffer.from(
    createHmac("sha256", secret).update(`${t}.`).update(body).digest("hex")
  )
  const given = Buffer.from(parts.get("v1") ?? "")
  const inTime = Math.abs(nowSeconds - Number(t)) <= MAX_AGE_SECONDS
  // timingSafeEqual takes as long whatever the values are, and needs two of the same length.
  return given.length === expected.length && timingSafeEqual(given, expected) && inTime
}

type Ack = { status: "succeeded" | "failed"; message?: string; retry?: boolean }

/**
 * The deliveries by their Postfly-Delivery-Id: "running" while the agent works on one, "done" when
 * it did. They are in memory in this example. Keep them in your database, so that they outlive a
 * restart.
 */
const runs = new Map<string, "running" | "done">()

/**
 * Where and with what a delivery that runs is acknowledged: the address and the token of its
 * latest attempt. A token is good for one attempt, and Postfly sends a delivery again when the
 * time for its acknowledgement is up.
 */
const acks = new Map<string, { url: string; token: string }>()

/** Runs the agent on the body of a delivery, and acknowledges the delivery when it is done. */
function runAgent(key: string, body: Buffer) {
  // The body is the agent's input, and never a part of the command: it is what anyone sent.
  const agent = spawn(command, { shell: true })
  const out: Buffer[] = []
  const err: Buffer[] = []
  agent.stdout.on("data", (chunk: Buffer) => out.push(chunk))
  agent.stderr.on("data", (chunk: Buffer) => err.push(chunk))
  // An agent that does not read all of its input ends it early, and that is no failure.
  agent.stdin.on("error", () => {})
  agent.stdin.end(body)

  let ended = false
  const end = (succeeded: boolean) => {
    if (ended) return
    ended = true
    const said = Buffer.concat(succeeded || err.length === 0 ? out : err).toString("utf8")
    const last = said.trim().split(/\r?\n/).pop() ?? ""
    const ack: Ack = { status: succeeded ? "succeeded" : "failed" }
    // Counted in characters, as Postfly counts them, not in UTF-16 units.
    if (last !== "") ack.message = Array.from(last).slice(0, MESSAGE_MAX).join("")
    if (!succeeded) ack.retry = true
    // Work that failed leaves no run behind, so that the next attempt runs the agent again.
    if (succeeded) runs.set(key, "done")
    else runs.delete(key)
    const to = acks.get(key)
    acks.delete(key)
    console.log(`agent ${ack.status} for ${key}`)
    if (to) void acknowledge(key, to.url, to.token, ack)
  }
  agent.on("error", () => end(false))
  agent.on("close", (code) => end(code === 0))
}

/** Sends the acknowledgement, and again for a while when it does not get through. */
async function acknowledge(key: string, url: string, token: string, ack: Ack) {
  for (let wait of [1, 2, 4, 8, 16, 0]) {
    try {
      const answer = await fetch(url, {
        method: "POST",
        headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
        body: JSON.stringify(ack),
        signal: AbortSignal.timeout(10_000),
      })
      if (answer.ok) {
        console.log(`acknowledged ${key} as ${ack.status}`)
        return
      }
      // Sent again, these would be refused again: the token is of an attempt before (401), or
      // the delivery no longer awaits this acknowledgement (409).
      if ([400, 401, 409].includes(answer.status)) {
        console.log(`not acknowledged ${key}: ${answer.status}`)
        return
      }
      const later = Number(answer.headers.get("retry-after"))
      if (wait > 0 && Number.isInteger(later)) wait = Math.max(wait, later)
    } catch {
      // No answer: it is sent again.
    }
    await new Promise((resolve) => setTimeout(resolve, wait * 1000))
  }
  console.log(`not acknowledged ${key}`)
}

const secret = process.env.POSTFLY_SIGNING_SECRET ?? ""
const postflyUrl = (process.env.POSTFLY_URL ?? "").replace(/\/+$/, "")
const command = process.env.AGENT_COMMAND ?? ""
if (secret === "" || postflyUrl === "" || command === "") {
  console.error("Set POSTFLY_SIGNING_SECRET, POSTFLY_URL and AGENT_COMMAND.")
  process.exit(1)
}

createServer(async (request, response) => {
  // The body as it arrived, before anything parses it: the signature is of these bytes.
  const chunks: Buffer[] = []
  for await (const chunk of request) chunks.push(chunk as Buffer)
  const body = Buffer.concat(chunks)

  const signature = request.headers["postfly-signature"]
  if (!isFromPostfly(secret, typeof signature === "string" ? signature : undefined, body)) {
    return answer(response, 401, "The signature does not match.")
  }
  // A test request from the page of the destination carries no event.
  if (request.headers["postfly-test"] === "true") {
    return answer(response, 200, "The test request arrived.")
  }
  // Not Idempotency-Key, which a replay has too: a replay is to run the agent again.
  const key = request.headers["postfly-delivery-id"]
  if (typeof key !== "string" || key === "") {
    return answer(response, 400, "The request has no Postfly-Delivery-Id.")
  }
  const url = request.headers["postfly-ack-url"]
  const token = request.headers["postfly-ack-token"]
  // The signature is of the body, and not of the headers: an acknowledgement, with its token,
  // goes to Postfly and nowhere else.
  if (
    typeof url !== "string" ||
    !url.startsWith(`${postflyUrl}/ack/`) ||
    typeof token !== "string" ||
    token === ""
  ) {
    return answer(response, 400, "The request has no Postfly-Ack-Url of Postfly, or no token.")
  }

  const run = runs.get(key)
  if (run === "done") return answer(response, 200, "This delivery was handled before.")
  acks.set(key, { url, token })
  if (run === undefined) {
    runs.set(key, "running")
    runAgent(key, body)
  }
  answer(response, 202, "Taken. The agent runs, and acknowledges it when it is done.")
}).listen(Number(process.env.PORT ?? 3000))

function answer(response: ServerResponse, status: number, text: string) {
  response.writeHead(status, { "Content-Type": "text/plain; charset=utf-8" }).end(`${text}\n`)
}
