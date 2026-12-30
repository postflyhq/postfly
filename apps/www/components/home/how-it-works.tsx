import { Eyebrow, Lead, SECTION, SectionTitle, WRAP, DISPLAY } from "@/components/home/parts"
import { cn } from "@workspace/ui/lib/utils"

const STEPS = [
  {
    title: "Receive",
    text: (
      <>
        Each source gets a stable URL, like{" "}
        <span className="font-mono text-[13px] text-stone-800 dark:text-stone-200">
          /in/stripe-prod
        </span>
        . Point the sender at it once.
      </>
    ),
  },
  {
    title: "Verify",
    text: "The signature is checked against the raw bytes. Forged or tampered requests never get in.",
  },
  {
    title: "Store",
    text: "The event is written to Postgres before Postfly answers 200. Nothing lives only in memory.",
  },
  {
    title: "Route",
    text: "Connections fan one event out to many destinations. Filter rules decide who gets what.",
  },
  {
    title: "Deliver",
    text: "Each destination gets the original body, with retries and backoff until it answers 2xx.",
  },
]

export function HowItWorks() {
  return (
    <section
      id="how"
      className="border-y border-stone-200 bg-white dark:border-stone-800 dark:bg-stone-900"
    >
      <div className={cn(WRAP, SECTION)}>
        <div className="flex max-w-[720px] flex-col gap-4">
          <Eyebrow>How it works</Eyebrow>
          <SectionTitle>One flight path for every event</SectionTitle>
          <Lead>
            Senders point at a Postfly URL. Postfly does the careful part, then hands each event to
            the services that should get it.
          </Lead>
        </div>
        <ol className="m-0 mt-16 grid list-none grid-cols-[repeat(auto-fit,minmax(190px,1fr))] gap-x-7 gap-y-10 p-0">
          {STEPS.map((step, index) => {
            const last = index === STEPS.length - 1
            return (
              <li
                key={step.title}
                className={cn(
                  "flex flex-col gap-3 border-t-2 pt-[22px]",
                  // The path is dashed up to the last step, which it reaches.
                  last ? "border-solid border-orange-500" : "border-dashed border-orange-400"
                )}
              >
                <span className="font-mono text-[13px] font-medium text-orange-700 dark:text-orange-400">
                  {String(index + 1).padStart(2, "0")}
                </span>
                <h3 className={cn(DISPLAY, "m-0 text-[24px] font-bold")}>{step.title}</h3>
                <p className="m-0 text-[15px] leading-[1.6] text-stone-600 dark:text-stone-400">
                  {step.text}
                </p>
              </li>
            )
          })}
        </ol>
      </div>
    </section>
  )
}
