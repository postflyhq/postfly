import { Icon, type IconName } from "@/components/home/icons"
import { Eyebrow, Lead, SECTION, SectionTitle, WRAP } from "@/components/home/parts"
import { cn } from "@workspace/ui/lib/utils"

const POINTS = [
  "Filter by source, status and time, or search by event ID",
  "Retry one failure, or bulk-retry a whole outage",
  "Replays are new deliveries, so history is never rewritten",
]

const PILL = "inline-flex items-center gap-[5px] rounded-full px-2.5 text-[12px] font-semibold"

function State({
  icon,
  className,
  children,
}: {
  icon: IconName
  className: string
  children: string
}) {
  return (
    <span className={cn(PILL, "py-[3px]", className)}>
      <Icon name={icon} className="size-3.5" />
      {children}
    </span>
  )
}

/** The waits of the retry policy, and how far the delivery that retries has come. */
const SCHEDULE: [wait: string, bar: string, label: string][] = [
  ["10s", "bg-red-400", "text-stone-400"],
  ["30s", "bg-red-400", "text-stone-400"],
  ["2m", "bg-amber-400", "text-amber-400"],
  ["10m", "bg-stone-700", "text-stone-400"],
  ["1h", "bg-stone-700", "text-stone-400"],
  ["6h", "bg-stone-700", "text-stone-400"],
  ["12h", "bg-stone-700", "text-stone-400"],
]

const DELIVERY =
  "flex flex-wrap items-center gap-x-3 gap-y-1.5 rounded-xl border bg-stone-900 px-4 py-3.5"
const NAME = "flex-[1_1_140px] font-mono text-[14px] text-stone-50"
const DETAIL = "basis-full font-mono text-[12px] text-stone-400"
/** The buttons of the picture: they look like those of the web UI, and do nothing here. */
const BUTTON = "flex min-h-10 items-center gap-1.5 rounded-lg px-4 text-[14px] font-semibold"

/** The page of an event in the web UI, as a picture of what it shows. */
function EventPreview() {
  return (
    <div className="overflow-hidden rounded-[20px] border border-stone-800 bg-stone-950 text-stone-200 shadow-inspector">
      <div className="flex items-center gap-2 border-b border-stone-800 px-[18px] py-3.5">
        {[0, 1, 2].map((dot) => (
          <span key={dot} aria-hidden="true" className="size-2.5 rounded-full bg-stone-700" />
        ))}
        <span className="ml-2.5 overflow-hidden font-mono text-[12px] text-ellipsis whitespace-nowrap text-stone-400">
          Events / 0193f2a8-7c41-7a3e
        </span>
      </div>
      <div className="flex flex-col gap-[18px] p-[22px]">
        <div className="flex flex-wrap items-center gap-2.5">
          <span className="rounded-md bg-stone-800 px-2.5 py-1 font-mono text-[12px] text-stone-200">
            stripe-prod
          </span>
          <span className="font-mono text-[16px] font-medium text-stone-50">invoice.paid</span>
          <span className={cn(PILL, "bg-emerald-400/12 py-1 text-emerald-400")}>
            <Icon name="shield" className="size-3.5" />
            Signature verified
          </span>
          <span className="ml-auto text-[13px] text-stone-400">Received 14:02:11</span>
        </div>
        <div className="text-[12px] font-semibold tracking-[0.08em] text-stone-400 uppercase">
          3 deliveries
        </div>
        <div className={cn(DELIVERY, "border-stone-800")}>
          <span className={NAME}>billing-api</span>
          <State icon="check" className="bg-emerald-400/12 text-emerald-400">
            Succeeded
          </State>
          <span className={DETAIL}>200 OK · 84 ms · attempt 1</span>
        </div>
        <div className={cn(DELIVERY, "border-stone-600")}>
          <span className={NAME}>ledger-worker</span>
          <State icon="deliver" className="bg-amber-400/12 text-amber-400">
            Retrying
          </State>
          <span className={DETAIL}>503 on attempt 3 of 8 · next try in 2m</span>
          <div className="mt-2 grid basis-full grid-cols-7 gap-1">
            {SCHEDULE.map(([wait, bar, label]) => (
              <div key={wait}>
                <div className={cn("h-1 rounded-[2px]", bar)} />
                <div className={cn("mt-1.5 font-mono text-[11px]", label)}>{wait}</div>
              </div>
            ))}
          </div>
        </div>
        <div className={cn(DELIVERY, "border-stone-800")}>
          <span className={NAME}>slack-alerts</span>
          <State icon="filtered" className="bg-stone-400/14 text-stone-300">
            Filtered
          </State>
          <span className={DETAIL}>rule: $.data.object.amount_paid ≥ 100000</span>
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-2.5 border-t border-stone-800 bg-stone-900 px-[22px] py-4">
        <span className={cn(BUTTON, "bg-orange-400 text-stone-950")}>
          <Icon name="replay" className="size-4" />
          Replay
        </span>
        <span className={cn(BUTTON, "border border-stone-700 text-stone-200")}>View payload</span>
        <span className="ml-auto text-[12px] text-stone-400">Stored before 200 · kept 30 days</span>
      </div>
    </div>
  )
}

export function Inspector() {
  return (
    <section id="inspector" className={cn(WRAP, SECTION, "flex flex-wrap items-center gap-14")}>
      <div className="flex min-w-0 flex-[1_1_400px] flex-col gap-5">
        <Eyebrow>Inspector</Eyebrow>
        <SectionTitle>See every attempt. Replay any event.</SectionTitle>
        <Lead>
          When something breaks downstream, you shouldn&apos;t be digging through logs. Postfly
          shows each event, every delivery and every response, and gets you back on track in one
          click.
        </Lead>
        <ul className="m-0 mt-2 flex list-none flex-col gap-3 p-0 text-[16px] text-stone-700 dark:text-stone-300">
          {POINTS.map((point) => (
            <li key={point} className="flex items-start gap-2.5">
              <Icon name="check" className="mt-0.5 text-orange-700 dark:text-orange-400" />
              {point}
            </li>
          ))}
        </ul>
      </div>
      <div className="min-w-0 flex-[1_1_480px]">
        <EventPreview />
      </div>
    </section>
  )
}
