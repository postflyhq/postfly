import {
  ButtonLink,
  CARD,
  DISPLAY,
  Eyebrow,
  GRID,
  Lead,
  SECTION,
  SectionTitle,
  WRAP,
} from "@/components/home/parts"
import { LINKS } from "@/lib/links"
import { cn } from "@workspace/ui/lib/utils"

const CARDS = [
  {
    title: "Self-hosted by design",
    text: (
      <>
        Events, secrets and logs stay in your Postgres. No account to create, nothing phoning home
        to run it.
      </>
    ),
  },
  {
    title: "Add a provider in an afternoon",
    text: (
      <>
        Implement one verifier, add a test, open a pull request. Shopify, Slack, Twilio, Paddle and
        Linear are waiting.
      </>
    ),
  },
  {
    title: "No paperwork to contribute",
    text: (
      <>
        No CLA. Sign off your commits with{" "}
        <span className="font-mono text-[13px] text-stone-800 dark:text-stone-200">
          git commit -s
        </span>{" "}
        and you&apos;re done.
      </>
    ),
  },
]

export function OpenSource() {
  return (
    <section className={cn(WRAP, SECTION)}>
      <div className="flex flex-wrap items-end justify-between gap-x-12 gap-y-6">
        <div className="flex max-w-[680px] flex-col gap-4">
          <Eyebrow>Open source</Eyebrow>
          <SectionTitle>Open source, all of it</SectionTitle>
          <Lead>
            Postfly is Apache-2.0 licensed and runs on your own servers. Your webhook payloads never
            pass through anyone else&apos;s.
          </Lead>
        </div>
        <div className="flex flex-wrap gap-3">
          <ButtonLink href={LINKS.github} look="dark">
            View on GitHub
          </ButtonLink>
          <ButtonLink href={LINKS.goodFirstIssues} look="outline">
            Good first issues
          </ButtonLink>
        </div>
      </div>
      <div className={cn(GRID, "mt-12")}>
        {CARDS.map((card) => (
          <div key={card.title} className={CARD}>
            <h3 className={cn(DISPLAY, "m-0 text-[21px] font-bold")}>{card.title}</h3>
            <p className="m-0 text-[15px] leading-[1.6] text-stone-600 dark:text-stone-400">
              {card.text}
            </p>
          </div>
        ))}
      </div>
    </section>
  )
}
