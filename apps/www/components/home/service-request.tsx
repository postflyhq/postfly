import { CodeWindow, Eyebrow, Lead, SECTION, SectionTitle, WRAP } from "@/components/home/parts"
import { cn } from "@workspace/ui/lib/utils"

const HEADERS = [
  ["Idempotency-Key", "The same on every retry of a delivery. Store it, and a repeat is a no-op."],
  ["Postfly-Attempt", "Which try this is, so you can log and alert sensibly."],
  [
    "Postfly-Signature",
    "An optional HMAC, so your service can check the request came from Postfly.",
  ],
]

const Name = ({ children }: { children: string }) => (
  <span className="text-orange-300">{children}</span>
)

/** What a service gets from Postfly: the body as it came, and the headers of Postfly. */
export function ServiceRequest() {
  return (
    <section className="border-b border-stone-200 bg-white dark:border-stone-800 dark:bg-stone-900">
      <div className={cn(WRAP, SECTION, "flex flex-wrap items-center gap-14")}>
        <div className="flex min-w-0 flex-[1_1_400px] flex-col gap-5">
          <Eyebrow>At your service</Eyebrow>
          <SectionTitle>Exactly what the sender sent. Plus what you need.</SectionTitle>
          <Lead>
            Postfly forwards the body byte for byte. Its headers tell your handler which event this
            is, which attempt, and how to stay idempotent.
          </Lead>
          <dl className="mt-2 mb-0 flex flex-col gap-4">
            {HEADERS.map(([name, text]) => (
              <div key={name}>
                <dt className="font-mono text-[14px] font-medium text-orange-700 dark:text-orange-400">
                  {name}
                </dt>
                <dd className="mx-0 mt-1 mb-0 text-[15px] leading-[1.55] text-stone-600 dark:text-stone-400">
                  {text}
                </dd>
              </div>
            ))}
          </dl>
        </div>
        <CodeWindow
          name="What billing-api receives"
          note="attempt 3"
          // On the dark section it is darker still, as the dark sections have their code.
          className="flex-[1_1_520px] dark:bg-stone-950 dark:ring-1 dark:ring-stone-800"
        >
          <span className="text-orange-400">POST</span>
          {` /webhooks/stripe HTTP/1.1
Host: billing-api.internal
Content-Type: application/json
`}
          <Name>Idempotency-Key:</Name> 0193f2a8-7c41…:0193e011-52aa…{"\n"}
          <Name>Postfly-Event-Id:</Name> 0193f2a8-7c41-7a3e-9b1d-5e0c2f8a4d11{"\n"}
          <Name>Postfly-Delivery-Id:</Name> 0193f2a9-0b17-7f52-a1c4-88d6e3b0c9f2{"\n"}
          <Name>Postfly-Attempt:</Name> 3{"\n"}
          <Name>Postfly-Signature:</Name> t=1765894931,v1=5f2c9e…{"\n\n"}
          <span className="text-stone-400">{'{"id":"evt_1QxR…","type":"invoice.paid", …}'}</span>
        </CodeWindow>
      </div>
    </section>
  )
}
