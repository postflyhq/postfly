import type { CSSProperties } from "react"

import { Icon, type IconName } from "@/components/home/icons"
import { cn } from "@workspace/ui/lib/utils"

/*
 * "Webhooks in flight": four senders, Postfly and four services, on a stage of its own. Every
 * place and size is a pixel of the stage, written as a part of its width (`cqw`) or as a
 * percentage, so that the whole stage grows and shrinks together. What moves is CSS
 * (`flight-*` in global.css), on one loop of 8 seconds. The times below are the seconds of
 * that loop at which each part starts. In the dark theme the panel has the colors of the dark
 * diagram of the README (.github/assets/postfly-flow-dark.svg).
 */

type Tone = "verified" | "forged" | "delivered" | "retrying"
/** A flash: its color, and the second at which it starts. */
type Hit = [tone: Tone, at: number]
type Style = CSSProperties & Record<`--${string}`, string>

interface Sender {
  name: string
  short: string
  event: string
  forged?: boolean
  hits: Hit[]
}

interface Service {
  name: string
  short: string
  detail: string
  shortDetail: string
  /** Words that stand over the detail for a moment. */
  pop?: [words: string, at: number]
  hits: Hit[]
}

interface Step {
  label: string
  icon: IconName
  hits: Hit[]
}

const SENDERS: Sender[] = [
  { name: "Stripe", short: "Stripe", event: "invoice.paid", hits: [["verified", 0]] },
  { name: "GitHub", short: "GitHub", event: "push", hits: [["verified", 2]] },
  { name: "Any HMAC sender", short: "HMAC", event: "order.created", hits: [["verified", 5.4]] },
  {
    name: "Unknown sender",
    short: "Unknown",
    event: "forged signature",
    forged: true,
    hits: [["forged", 3.6]],
  },
]

const SERVICES: Service[] = [
  {
    name: "billing-api",
    short: "billing",
    detail: "200 · 84 ms",
    shortDetail: "200",
    hits: [["delivered", 3.8]],
  },
  {
    name: "ledger-worker",
    short: "ledger",
    detail: "503, then 200 on retry",
    shortDetail: "503 → 200",
    pop: ["503 · retrying", 3.8],
    hits: [
      ["retrying", 3.8],
      ["delivered", 6.2],
    ],
  },
  {
    name: "ci-runner",
    short: "ci-runner",
    detail: "200 · 41 ms",
    shortDetail: "200",
    hits: [["delivered", 5.8]],
  },
  {
    name: "slack-alerts",
    short: "slack",
    detail: "200 · 120 ms",
    shortDetail: "200",
    // Its packet leaves at 7.6 and lands at 1.2 of the next loop.
    hits: [["delivered", 9.2]],
  },
]

const STEPS: Step[] = [
  {
    label: "Verify signature",
    icon: "shield",
    hits: [
      ["verified", 1.6],
      ["verified", 3.6],
      ["forged", 5.2],
      ["verified", 7],
    ],
  },
  {
    label: "Store in Postgres",
    icon: "database",
    hits: [
      ["verified", 1.8],
      ["verified", 3.8],
      ["verified", 7.2],
    ],
  },
  {
    label: "Route and filter",
    icon: "route",
    hits: [
      ["verified", 2],
      ["verified", 4],
      ["verified", 7.4],
    ],
  },
  {
    label: "Deliver and retry",
    icon: "deliver",
    hits: [
      ["verified", 2.2],
      ["verified", 4.2],
      ["retrying", 4.6],
      ["verified", 7.6],
    ],
  },
]

const REJECTED: [words: string, at: number] = ["Forged request rejected · 401", 5.2]

/**
 * The packets: which line each one travels, in to Postfly from a sender or out to a service,
 * and the second at which it leaves. A packet lands 1.6 seconds after it leaves.
 */
const PACKETS: { line: "in" | "out"; index: number; at: number; forged?: boolean }[] = [
  { line: "in", index: 0, at: 0 },
  { line: "in", index: 1, at: 2 },
  { line: "in", index: 2, at: 5.4 },
  { line: "in", index: 3, at: 3.6, forged: true },
  { line: "out", index: 0, at: 2.2 },
  { line: "out", index: 1, at: 2.2 },
  { line: "out", index: 1, at: 4.6 },
  { line: "out", index: 2, at: 4.2 },
  { line: "out", index: 3, at: 7.6 },
]

const seconds = (at: number) => `${at.toFixed(1)}s`
const part = (share: number) => `${(share * 100).toFixed(3)}`

/** The places and sizes on a stage, from its pixels. */
function stage(width: number, height: number) {
  return {
    width,
    height,
    x: (px: number) => `${part(px / width)}%`,
    y: (px: number) => `${part(px / height)}%`,
    u: (px: number) => `${part(px / width)}cqw`,
  }
}
type Stage = ReturnType<typeof stage>

/** A line from one point to another, which leaves and arrives level, across or down. */
function line(from: [number, number], to: [number, number], down: boolean) {
  const [x1, y1] = from
  const [x2, y2] = to
  if (down) {
    const middle = ((y1 + y2) / 2).toFixed(1)
    return `M ${x1} ${y1} C ${x1} ${middle}, ${x2} ${middle}, ${x2} ${y2}`
  }
  const middle = ((x1 + x2) / 2).toFixed(1)
  return `M ${x1} ${y1} C ${middle} ${y1}, ${middle} ${y2}, ${x2} ${y2}`
}

/** The lines of a stage, with the length of each, which a packet travels to its end. */
interface Lines {
  in: { d: string; length: number }[]
  out: { d: string; length: number }[]
}

function Hits({ hits }: { hits: Hit[] }) {
  return hits.map(([tone, at], index) => (
    <span
      key={index}
      className={cn("flight-hit", `flight-hit-${tone}`)}
      style={{ animationDelay: seconds(at) }}
    />
  ))
}

function Connectors({
  at,
  lines,
  gap,
  glow,
}: {
  at: Stage
  lines: Lines
  gap: number
  glow: string
}) {
  return (
    <svg
      aria-hidden="true"
      viewBox={`0 0 ${at.width} ${at.height}`}
      className="absolute top-0 left-0 size-full overflow-visible"
    >
      {[...lines.in, ...lines.out].map(({ d }) => (
        <path
          key={d}
          d={d}
          fill="none"
          strokeWidth={1.5}
          strokeDasharray={`2 ${gap}`}
          strokeLinecap="round"
          className="stroke-stone-300 dark:stroke-stone-700"
        />
      ))}
      {PACKETS.map((packet, index) => {
        const { d, length } = lines[packet.line][packet.index]!
        const style: Style = {
          "--l": `${length}px`,
          "--glow": glow,
          animationDelay: seconds(packet.at),
        }
        return (
          <path
            key={index}
            d={d}
            className={cn("flight-packet", packet.forged && "flight-packet-forged")}
            style={style}
          />
        )
      })}
    </svg>
  )
}

/** Postfly in the middle: the logo, the four steps, and what it says of a forged request. */
function Hub({
  at,
  box,
  look,
}: {
  at: Stage
  box: { left: number; top: number; width: number; height: number }
  look: {
    radius: number
    glow: number
    padding: [number, number]
    gap: number
    logo: number
    logoGap: number
    step: { height: number; radius: number; gap: number; padding: number; font: number }
    icon: number
    pop: number
  }
}) {
  return (
    <div
      className="absolute box-border flex flex-col items-stretch justify-center border border-orange-300 bg-white dark:border-orange-800 dark:bg-stone-900"
      style={{
        left: at.x(box.left),
        top: at.y(box.top),
        width: at.x(box.width),
        height: at.y(box.height),
        borderRadius: at.u(look.radius),
        boxShadow: `0 0 0 ${at.u(look.glow)} color-mix(in oklab, var(--color-orange-500) 10%, transparent)`,
        padding: `${at.u(look.padding[0])} ${at.u(look.padding[1])}`,
        gap: at.u(look.gap),
      }}
    >
      <img
        src="/brand/postfly-logo-light.svg"
        alt="Postfly"
        className="w-auto self-center dark:hidden"
        style={{ height: at.u(look.logo), marginBottom: at.u(look.logoGap) }}
      />
      <img
        src="/brand/postfly-logo-dark.svg"
        alt="Postfly"
        className="hidden w-auto self-center dark:block"
        style={{ height: at.u(look.logo), marginBottom: at.u(look.logoGap) }}
      />
      {STEPS.map((step) => (
        <div
          key={step.label}
          className="relative box-content flex items-center border border-stone-200 bg-stone-50 font-medium text-stone-800 dark:border-stone-800 dark:bg-stone-950 dark:text-stone-200"
          style={{
            height: at.u(look.step.height),
            borderRadius: at.u(look.step.radius),
            gap: at.u(look.step.gap),
            padding: `0 ${at.u(look.step.padding)}`,
            fontSize: at.u(look.step.font),
          }}
        >
          <Hits hits={step.hits} />
          <Icon
            name={step.icon}
            className="relative text-orange-700 dark:text-orange-400"
            style={{ width: at.u(look.icon), height: at.u(look.icon) }}
          />
          <span className="relative">{step.label}</span>
        </div>
      ))}
      <div
        className="flight-pop text-center font-semibold text-red-600 dark:text-red-400"
        style={{ fontSize: at.u(look.pop), animationDelay: seconds(REJECTED[1]) }}
      >
        {REJECTED[0]}
      </div>
    </div>
  )
}

const WIDE = stage(1136, 340)
/** The middle of each sender and service, and where its line meets Postfly. */
const WIDE_ROWS = [56, 132, 208, 284]
const WIDE_HUB_ROWS = [118, 162, 206, 250]
const WIDE_LENGTHS = [228, 219, 216, 220]
const WIDE_LINES: Lines = {
  in: WIDE_ROWS.map((y, i) => ({
    d: line([232, y], [448, WIDE_HUB_ROWS[i]!], false),
    length: WIDE_LENGTHS[i]!,
  })),
  out: WIDE_ROWS.map((y, i) => ({
    d: line([688, WIDE_HUB_ROWS[i]!], [904, y], false),
    length: WIDE_LENGTHS[i]!,
  })),
}

const CARD =
  "absolute box-border flex flex-col border border-stone-200 bg-white dark:border-stone-800 dark:bg-stone-900"
const COLUMN =
  "absolute font-semibold tracking-[0.1em] text-stone-600 uppercase dark:text-stone-400"
const NAME = "relative text-stone-900 dark:text-stone-50"
const DETAIL = "relative text-stone-600 dark:text-stone-400"
const FORGED = "text-red-600 dark:text-red-400"

/** The diagram across: senders at the left, Postfly in the middle, services at the right. */
function WideStage() {
  const at = WIDE
  const card = (left: number, y: number): CSSProperties => ({
    left: at.x(left),
    top: at.y(y - 28),
    width: at.x(232),
    height: at.y(56),
    borderRadius: at.u(12),
    padding: `0 ${at.u(16)}`,
    gap: at.u(3),
  })
  const columns: [string, number, number, string][] = [
    ["Senders", 0, 232, "text-left"],
    ["Postfly", 448, 240, "text-center"],
    ["Your services", 904, 232, "text-right"],
  ]

  return (
    <div className="@container relative aspect-[1136/340] w-full min-w-[760px]">
      <Connectors at={at} lines={WIDE_LINES} gap={6} glow="5px" />
      {columns.map(([label, left, width, align]) => (
        <div
          key={label}
          className={cn(COLUMN, align)}
          style={{ left: at.x(left), top: 0, width: at.x(width), fontSize: at.u(11) }}
        >
          {label}
        </div>
      ))}
      {SENDERS.map((sender, i) => (
        <div
          key={sender.name}
          className={cn(CARD, "justify-center")}
          style={card(0, WIDE_ROWS[i]!)}
        >
          <Hits hits={sender.hits} />
          <span className={cn(NAME, "font-semibold")} style={{ fontSize: at.u(15) }}>
            {sender.name}
          </span>
          <span
            className={cn(DETAIL, "font-mono", sender.forged && FORGED)}
            style={{ fontSize: at.u(12) }}
          >
            {sender.event}
          </span>
        </div>
      ))}
      {SERVICES.map((service, i) => (
        <div
          key={service.name}
          className={cn(CARD, "justify-center")}
          style={card(904, WIDE_ROWS[i]!)}
        >
          <Hits hits={service.hits} />
          <span className={cn(NAME, "font-mono font-medium")} style={{ fontSize: at.u(14.5) }}>
            {service.name}
          </span>
          <span className={DETAIL} style={{ fontSize: at.u(12) }}>
            {service.detail}
            {service.pop && (
              <span
                className="flight-hit flex items-center bg-amber-tint font-semibold whitespace-nowrap text-amber-800 dark:bg-amber-tint-dark dark:text-amber-400"
                style={{ animationDelay: seconds(service.pop[1]) }}
              >
                {service.pop[0]}
              </span>
            )}
          </span>
        </div>
      ))}
      <Hub
        at={at}
        box={{ left: 448, top: 36, width: 240, height: 296 }}
        look={{
          radius: 20,
          glow: 6,
          padding: [14, 16],
          gap: 7,
          logo: 26,
          logoGap: 5,
          step: { height: 40, radius: 9, gap: 9, padding: 12, font: 13 },
          icon: 16,
          pop: 11.5,
        }}
      />
    </div>
  )
}

const NARROW = stage(340, 470)
/** The middle of each sender and service, and where its line meets Postfly. */
const NARROW_COLUMNS = [39.5, 126.5, 213.5, 300.5]
const NARROW_HUB_COLUMNS = [110, 150, 190, 230]
const NARROW_LENGTHS = [90, 55, 55, 90]
const NARROW_LINES: Lines = {
  in: NARROW_COLUMNS.map((x, i) => ({
    d: line([x, 64], [NARROW_HUB_COLUMNS[i]!, 112], true),
    length: NARROW_LENGTHS[i]!,
  })),
  out: NARROW_COLUMNS.map((x, i) => ({
    d: line([NARROW_HUB_COLUMNS[i]!, 348], [x, 396], true),
    length: NARROW_LENGTHS[i]!,
  })),
}

/** The diagram downwards, for a phone: senders at the top, services at the bottom. */
function NarrowStage() {
  const at = NARROW
  const card = (x: number, top: number, height: number): CSSProperties => ({
    left: at.x(x - 39.5),
    top: at.y(top),
    width: at.x(79),
    height: at.y(height),
    borderRadius: at.u(10),
    padding: `0 ${at.u(4)}`,
    gap: at.u(2),
  })

  return (
    <div className="@container relative aspect-[340/470] w-full">
      <Connectors at={at} lines={NARROW_LINES} gap={5} glow="4px" />
      <div className={COLUMN} style={{ left: 0, top: at.y(0), fontSize: at.u(10) }}>
        Senders
      </div>
      {SENDERS.map((sender, i) => (
        <div
          key={sender.name}
          className={cn(CARD, "items-center justify-center text-center")}
          style={card(NARROW_COLUMNS[i]!, 20, 44)}
        >
          <Hits hits={sender.hits} />
          <span
            className={cn(NAME, "font-semibold", sender.forged && FORGED)}
            style={{ fontSize: at.u(12) }}
          >
            {sender.short}
          </span>
        </div>
      ))}
      <Hub
        at={at}
        box={{ left: 40, top: 112, width: 260, height: 236 }}
        look={{
          radius: 16,
          glow: 5,
          padding: [12, 14],
          gap: 6,
          logo: 22,
          logoGap: 4,
          step: { height: 36, radius: 8, gap: 8, padding: 10, font: 12.5 },
          icon: 15,
          pop: 11,
        }}
      />
      {SERVICES.map((service, i) => (
        <div
          key={service.name}
          className={cn(CARD, "items-center justify-center text-center")}
          style={card(NARROW_COLUMNS[i]!, 396, 48)}
        >
          <Hits hits={service.hits} />
          <span className={cn(NAME, "font-mono font-medium")} style={{ fontSize: at.u(11.5) }}>
            {service.short}
          </span>
          <span className={DETAIL} style={{ fontSize: at.u(10) }}>
            {service.shortDetail}
          </span>
        </div>
      ))}
      <div className={COLUMN} style={{ left: 0, top: at.y(452), fontSize: at.u(10) }}>
        Your services
      </div>
    </div>
  )
}

const LEGEND = [
  ["Verified event", "bg-orange-500"],
  ["Forged request", "bg-red-500"],
  ["Delivered", "bg-emerald-500 dark:bg-emerald-400"],
  ["Retrying", "bg-amber-500 dark:bg-amber-400"],
]

/**
 * The panel of the hero. Above 760 pixels it has the diagram across, which scrolls sideways
 * when its box is narrower than 760 pixels. Up to 760 it has the diagram downwards. Both
 * diagrams are for the eye: a screen reader gets one sentence of what they show.
 */
export function FlightPanel() {
  return (
    <div className="rounded-[24px] border border-stone-200 bg-white bg-[radial-gradient(var(--color-stone-200)_1px,transparent_1.5px)] bg-size-[22px_22px] px-7 pt-[18px] pb-6 shadow-flight dark:border-stone-800 dark:bg-stone-950 dark:bg-[radial-gradient(var(--color-dot-dark)_1px,transparent_1.5px)] upto-640:px-[14px] upto-640:pt-4 upto-640:pb-5">
      <div className="mb-4 flex flex-wrap items-center justify-between gap-x-6 gap-y-2.5">
        <div className="flex items-center gap-2.5 text-[14px] font-semibold text-stone-900 dark:text-stone-50">
          <span
            aria-hidden="true"
            className="flight-live size-2 rounded-full bg-orange-500 ring-4 ring-orange-500/22"
          />
          Webhooks in flight
        </div>
        <div
          aria-hidden="true"
          className="flex flex-wrap gap-x-[18px] gap-y-2 text-[13px] text-stone-600 dark:text-stone-400"
        >
          {LEGEND.map(([label, color]) => (
            <span key={label} className="inline-flex items-center gap-1.5">
              <span className={cn("size-2 rounded-full", color)} />
              {label}
            </span>
          ))}
        </div>
      </div>
      <p className="sr-only">
        Webhooks from Stripe, GitHub and any HMAC sender pass through Postfly, which verifies,
        stores, routes and delivers each one to your services and retries a delivery that fails,
        while a request with a forged signature is rejected.
      </p>
      <div aria-hidden="true" data-stage="wide" className="overflow-x-auto upto-760:hidden">
        <WideStage />
      </div>
      <div aria-hidden="true" data-stage="narrow" className="hidden upto-760:block">
        <NarrowStage />
      </div>
    </div>
  )
}
