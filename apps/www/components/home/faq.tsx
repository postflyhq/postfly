import { SECTION, SectionTitle, WRAP } from "@/components/home/parts"
import { cn } from "@workspace/ui/lib/utils"

const QUESTIONS = [
  [
    "How is this different from a webhook sending service?",
    "Sending services deliver your webhooks to your customers. Postfly is the other side: it receives webhooks from providers and delivers them to your own services.",
  ],
  [
    "What do I need to run it?",
    "Just Docker. The compose file runs PostgreSQL for you, or you can point Postfly at your own PostgreSQL 18+. Postfly is one container that serves the dashboard, the API and the webhook endpoints on one port.",
  ],
  [
    "What happens when my service is down?",
    "Postfly keeps trying on a backoff schedule, up to eight attempts over about a day. After that the delivery is marked failed, and you can retry or replay it from the dashboard.",
  ],
  [
    "Can my service still get a duplicate?",
    "Postfly drops duplicate requests from senders, but delivery is at-least-once: a timed-out attempt may have succeeded. Use the Idempotency-Key header and repeats are harmless.",
  ],
  [
    "Can I run more than one instance?",
    "Yes. Instances share one database safely: deliveries are claimed with row locks, so two instances never send the same attempt.",
  ],
  [
    "Which providers are supported?",
    "GitHub, Stripe, and any sender that signs with HMAC-SHA256. Adding another provider is a small, self-contained contribution.",
  ],
]

export function Faq() {
  return (
    <section
      id="faq"
      className="border-y border-stone-200 bg-white dark:border-stone-800 dark:bg-stone-900"
    >
      <div className={cn(WRAP, SECTION)}>
        <SectionTitle>Questions</SectionTitle>
        <div className="mt-12 grid grid-cols-[repeat(auto-fit,minmax(min(340px,100%),1fr))] gap-x-14 gap-y-10">
          {QUESTIONS.map(([question, answer]) => (
            <div
              key={question}
              className="flex flex-col gap-2.5 border-t border-stone-200 pt-6 dark:border-stone-800"
            >
              <h3 className="m-0 text-[18px] font-semibold">{question}</h3>
              <p className="m-0 text-[15px] leading-[1.65] text-stone-600 dark:text-stone-400">
                {answer}
              </p>
            </div>
          ))}
        </div>
      </div>
    </section>
  )
}
