import type { Metadata } from "next"

import { GuideLink } from "@/components/guide-link"
import { Section } from "@/components/section"
import { AiFeatures } from "@/components/settings/ai-features"
import { AI_SENT_GUIDE } from "@/lib/navigation"

export const metadata: Metadata = { title: "AI" }

/** The AI features: the model that Postfly asks, what goes to it, and a test of the connection. */
export default function AiPage() {
  return (
    <Section
      title="AI features"
      description={
        <>
          Postfly can ask a language model of your choice for help with what it has received, and
          never does by itself what the model says. See{" "}
          <GuideLink href={AI_SENT_GUIDE}>what is sent to the model</GuideLink>.
        </>
      }
    >
      <AiFeatures />
    </Section>
  )
}
