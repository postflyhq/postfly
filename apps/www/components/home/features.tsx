import { Icon, type IconName } from "@/components/home/icons"
import {
  CARD,
  DISPLAY,
  Eyebrow,
  GRID,
  Lead,
  SECTION,
  SectionTitle,
  WRAP,
} from "@/components/home/parts"
import { cn } from "@workspace/ui/lib/utils"

const FEATURES: { icon: IconName; title: string; text: string }[] = [
  {
    icon: "shield",
    title: "Verified on raw bytes",
    text: "Signatures are checked against the exact bytes the sender signed, before anything parses them. Presets for GitHub, Stripe and generic HMAC.",
  },
  {
    icon: "database",
    title: "Stored before 200",
    text: "Every request is in Postgres before Postfly answers. If the sender got a 200, the event is safe, whatever happens next.",
  },
  {
    icon: "route",
    title: "Fan-out with filters",
    text: "One source, many destinations. JSONPath and header rules decide who gets what, and filtered events stay visible.",
  },
  {
    icon: "layers",
    title: "Duplicates dropped",
    text: "Dedupe on the provider's event ID, a body hash or any header. Senders retry; your services hear it once.",
  },
  {
    icon: "clock",
    title: "Retries that back off",
    text: "Eight attempts from 10 seconds to 12 hours, with jitter. Every attempt carries the same Idempotency-Key.",
  },
  {
    icon: "lock",
    title: "Safe destinations",
    text: "Every resolved IP is checked before each attempt. Cloud metadata addresses are always blocked, and an allowlist can lock destinations down further.",
  },
]

export function Features() {
  return (
    <section
      id="features"
      className="border-t border-stone-200 bg-white dark:border-stone-800 dark:bg-stone-900"
    >
      <div className={cn(WRAP, SECTION)}>
        <div className="flex max-w-[760px] flex-col gap-4">
          <Eyebrow>Features</Eyebrow>
          <SectionTitle>Built for the receiving end</SectionTitle>
          <Lead>
            Most webhook tools are built for sending. Postfly is built for the other side, where
            events quietly go missing.
          </Lead>
        </div>
        <div className={cn(GRID, "mt-14")}>
          {FEATURES.map((feature) => (
            <div key={feature.title} className={CARD}>
              <span className="flex size-10 items-center justify-center rounded-[10px] bg-orange-100 text-orange-700 dark:bg-orange-500/15 dark:text-orange-400">
                <Icon name={feature.icon} />
              </span>
              <h3 className={cn(DISPLAY, "mt-1 mb-0 text-[21px] font-bold")}>{feature.title}</h3>
              <p className="m-0 text-[15px] leading-[1.6] text-stone-600 dark:text-stone-400">
                {feature.text}
              </p>
            </div>
          ))}
        </div>
        <p className="mt-8 mb-0 text-[15px] leading-[1.7] text-stone-600 dark:text-stone-400">
          <strong className="text-stone-900 dark:text-stone-50">Also included:</strong> secrets
          encrypted with AES-256-GCM · API keys for automation · Prometheus metrics · an OpenAPI
          spec
        </p>
      </div>
    </section>
  )
}
