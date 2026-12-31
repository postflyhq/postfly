import type { Metadata } from "next"

import { GuideLink } from "@/components/guide-link"
import { Section } from "@/components/section"
import { CreateKey } from "@/components/settings/create-key"
import { InstanceFacts } from "@/components/settings/instance-facts"
import { KeyList } from "@/components/settings/key-list"
import { API_KEY_GUIDE } from "@/lib/navigation"

export const metadata: Metadata = { title: "Settings" }

/** The first tab of the settings: the API keys and the instance. */
export default function SettingsPage() {
  return (
    <>
      {/* First, so that a link to the keys finds them at the top, also before they are there. */}
      <Section
        id="api-keys"
        title="API keys"
        description={
          <>
            A program uses the API with a key. It may read, or read and write, as you choose. No key
            can manage the keys, and a key works until it is revoked. See{" "}
            <GuideLink href={API_KEY_GUIDE}>what a key can do</GuideLink>.
          </>
        }
      >
        <div>
          <CreateKey />
        </div>
        <KeyList />
      </Section>
      <Section title="This instance">
        <InstanceFacts />
      </Section>
    </>
  )
}
