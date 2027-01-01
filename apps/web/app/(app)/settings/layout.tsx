import { PageHeader } from "@/components/page-header"
import { SettingsTabs } from "@/components/settings/settings-tabs"

/** The settings: their title and their tabs above each of their pages. */
export default function SettingsLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return (
    <>
      <PageHeader
        title="Settings"
        description="The API keys, what this instance is, and what was done through the API."
      />
      <SettingsTabs />
      {children}
    </>
  )
}
