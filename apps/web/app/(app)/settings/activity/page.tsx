import type { Metadata } from "next"
import { Suspense } from "react"

import { Section } from "@/components/section"
import { AuditList, AuditListSkeleton } from "@/components/settings/audit-list"

export const metadata: Metadata = { title: "Activity" }

export default function ActivityPage() {
  return (
    <Section
      title="Activity"
      description="What users and API keys did through the API, what was refused, and the sign-ins that failed. The newest first."
    >
      {/* The list reads its filters from the address, as the list of events does. */}
      <Suspense fallback={<AuditListSkeleton />}>
        <AuditList />
      </Suspense>
    </Section>
  )
}
