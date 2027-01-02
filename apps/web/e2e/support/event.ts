import type { Locator, Page } from "@playwright/test"

/** The parts of the page of an event, as a test finds them. */
export function eventPage(page: Page) {
  const main = page.getByRole("main")
  const part = (name: string) => main.getByRole("region", { name, exact: true })
  const deliveries = part("Deliveries")
  const delivery = (number: number) =>
    deliveries.getByRole("listitem", { name: `Delivery ${number}`, exact: true })
  const attemptList = (number: number) =>
    delivery(number).getByRole("list", { name: `Attempts of delivery ${number}` })
  const headers = main.getByRole("table", { name: "Headers of the request" })
  const dialog = page.getByRole("dialog", { name: "Replay this event" })
  return {
    /** The id of the event, whole. */
    id: main.locator("h1 + p code"),
    copyId: main.getByRole("button", { name: /^Cop(y|ied) the id of the event$/ }),
    /** What the page says about the request under a name, such as "Source". */
    fact: (name: string) =>
      main
        .locator("dl > div")
        .filter({ has: page.locator("dt", { hasText: new RegExp(`^${name}$`) }) })
        .locator("dd"),
    deliveries,
    /** The deliveries, by their numbers: 1 is the oldest. */
    all: deliveries.locator("ol > li[aria-label^='Delivery ']"),
    delivery,
    state: (number: number) => delivery(number).locator('[data-slot="badge"]'),
    attempts: (number: number) => attemptList(number).getByRole("listitem"),
    /** The lines that open what the destination answered, one for each attempt it answered. */
    answerOpeners: (number: number) => attemptList(number).locator("summary"),
    /** The answer of the destination to an attempt, which a click on its line opens. */
    answer: (number: number, attempt = 1) => ({
      opener: attemptList(number)
        .locator("summary")
        .nth(attempt - 1),
      body: delivery(number).getByLabel(
        `Body of the answer to attempt ${attempt} of delivery ${number}`
      ),
      headers: delivery(number).getByRole("table", {
        name: `Headers of the answer to attempt ${attempt} of delivery ${number}`,
      }),
    }),
    retry: (number: number) =>
      delivery(number).getByRole("button", { name: `Retry delivery #${number}` }),
    /** Why a delivery fails, while its latest attempt failed. */
    diagnosis: (number: number) =>
      delivery(number).getByRole("region", { name: `Why delivery ${number} fails`, exact: true }),
    /** The button that asks a model why a delivery fails, while the AI features are on. */
    explain: (number: number) =>
      delivery(number).getByRole("button", { name: "Explain this failure", exact: true }),
    /** What the model said about a failure. */
    explanation: (number: number) =>
      delivery(number).getByRole("region", {
        name: `AI explanation of delivery ${number}`,
        exact: true,
      }),
    /** What the audit log has about the event and its deliveries, the newest first. */
    activity: part("Activity"),
    activityRows: part("Activity")
      .getByRole("table", { name: "Activity of the event" })
      .locator("tbody tr"),
    /**
     * The words of the action of a row of the activity, and the delivery below them. Who did it
     * is below them too, on a phone alone.
     */
    activityAction: (row: Locator) => row.locator("td").nth(1).locator("span > span:visible"),
    body: part("Body"),
    pretty: main.getByLabel("The body, laid out for reading"),
    raw: main.getByLabel("The body as it was sent"),
    look: (name: "Pretty" | "Raw") => main.getByRole("tab", { name }),
    copyBody: main.getByRole("button", { name: /^Cop(y|ied) the body$/ }),
    download: main.getByRole("link", { name: "Download" }),
    headers,
    /** The value of a header of the request, by its name. */
    header: (name: string) =>
      headers
        .locator("tbody tr")
        .filter({ has: page.locator("td:first-child", { hasText: new RegExp(`^${name}$`, "i") }) })
        .locator("td")
        .nth(1),
    /** The button of the page that asks for a replay, and the question that it opens. */
    replay: main.getByRole("button", { name: "Replay" }),
    dialog,
    connection: (name: string | RegExp) => dialog.getByRole("checkbox", { name }),
    confirm: dialog.getByRole("button", { name: "Replay" }),
    cancel: dialog.getByRole("button", { name: "Cancel" }),
    refused: dialog.getByRole("alert"),
    loading: page.getByRole("status", { name: "Loading the event" }),
    problem: main.getByRole("alert"),
    stale: main.getByRole("status").filter({ hasText: "Not up to date" }),
    toast: page.locator("[data-sonner-toast]"),
  }
}

/** The requests for an event that a page sends from now on: one entry for each. */
export function eventRequests(page: Page, eventId: string) {
  const asked: string[] = []
  page.on("request", (request) => {
    if (new URL(request.url()).pathname === `/api/events/${eventId}`) {
      asked.push(request.method())
    }
  })
  return asked
}
