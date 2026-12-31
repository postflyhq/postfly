import { CircleCheckIcon, CircleXIcon, type LucideIcon, ShieldXIcon } from "lucide-react"

import { Badge } from "@workspace/ui/components/badge"
import { cn } from "@workspace/ui/lib/utils"

import { type AuditResult, resultLabel } from "@/lib/audit/entries"

/**
 * What a result looks like: the colors of the states that are like it, done as succeeded,
 * refused as retrying (a look, and nothing that broke), and failed as failed. The icon and the
 * words say it too.
 */
const LOOKS: Record<AuditResult, { icon: LucideIcon; className: string }> = {
  ok: {
    icon: CircleCheckIcon,
    className:
      "border-emerald-200 bg-emerald-50 text-emerald-800 dark:border-emerald-900 dark:bg-emerald-950 dark:text-emerald-300",
  },
  denied: {
    icon: ShieldXIcon,
    className:
      "border-amber-200 bg-amber-50 text-amber-800 dark:border-amber-900 dark:bg-amber-950 dark:text-amber-300",
  },
  error: {
    icon: CircleXIcon,
    className:
      "border-red-200 bg-red-50 text-red-800 dark:border-red-900 dark:bg-red-950 dark:text-red-300",
  },
}

/** What came of a request that the audit log noted, as a badge: an icon, words and a color. */
export function AuditResultBadge({ result }: { result: string }) {
  const look = (LOOKS as Record<string, (typeof LOOKS)[AuditResult]>)[result]
  const Icon = look?.icon ?? CircleXIcon
  return (
    <Badge variant="outline" className={cn("gap-1", look?.className)}>
      <Icon aria-hidden="true" />
      {resultLabel(result)}
    </Badge>
  )
}
