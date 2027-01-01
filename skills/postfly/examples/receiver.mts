// A receiver of Postfly's deliveries, in TypeScript for Node.js 24 or later, with nothing but
// Node.js itself:
//
//   POSTFLY_SIGNING_SECRET=<the signing secret of the destination> node receiver.mts
//
// It checks that each request comes from Postfly (Postfly-Signature), and does the work of a
// delivery once, however often Postfly sends it (Idempotency-Key). What it rests on:
// https://postfly.org/docs/deliveries#checking-that-a-request-comes-from-postfly
// https://postfly.org/docs/deliveries#handling-a-delivery-once
import { createHmac, timingSafeEqual } from "node:crypto"
import { createServer, type ServerResponse } from "node:http"

/** How old a signature may be, in seconds. A request that was recorded cannot be sent later. */
const MAX_AGE_SECONDS = 300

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

/**
 * The keys of the deliveries that were handled. They are in memory in this example. Keep them in
 * your database, in the transaction that does the work: they then outlive a restart, and work
 * that fails leaves no key behind, so that the next attempt does it.
 */
const handled = new Set<string>()

/** The work of a delivery. Read the body and act on the event here, after the check. */
function work(key: string, body: Buffer) {
  console.log(`handled ${key} (${body.length} bytes)`)
}

const secret = process.env.POSTFLY_SIGNING_SECRET ?? ""
if (secret === "") {
  console.error("Set POSTFLY_SIGNING_SECRET to the signing secret of the destination.")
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
  const key = request.headers["idempotency-key"]
  if (typeof key !== "string" || key === "") {
    return answer(response, 400, "The request has no Idempotency-Key.")
  }
  if (handled.has(key)) return answer(response, 200, "This delivery was handled before.")

  try {
    work(key, body)
  } catch {
    // An answer of 5xx, and Postfly tries the delivery again later.
    return answer(response, 500, "The work failed.")
  }
  handled.add(key)
  answer(response, 200, "Handled.")
}).listen(Number(process.env.PORT ?? 3000))

function answer(response: ServerResponse, status: number, text: string) {
  response.writeHead(status, { "Content-Type": "text/plain; charset=utf-8" }).end(`${text}\n`)
}
