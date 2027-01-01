import type { Metadata } from "next"

import { GuideLink } from "@/components/guide-link"
import { Section } from "@/components/section"
import { ConnectAgent } from "@/components/settings/connect-agent"
import { AGENTS_GUIDE } from "@/lib/navigation"

export const metadata: Metadata = { title: "AI agents" }

/** How an AI agent, such as Claude Code, connects to the MCP server of this instance. */
export default function AgentsPage() {
  return (
    <Section
      title="AI agents (MCP)"
      description={
        <>
          An AI agent, such as Claude Code, finds your webhooks, reads what their deliveries came to
          and retries what failed, through the MCP server of Postfly. See{" "}
          <GuideLink href={AGENTS_GUIDE}>how to connect one</GuideLink>.
        </>
      }
    >
      <ConnectAgent />
    </Section>
  )
}
