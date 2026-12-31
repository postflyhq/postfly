"use client"

import { XIcon } from "lucide-react"

import { Button } from "@workspace/ui/components/button"

import { Filter, type FilterChoice } from "@/components/filter"
import { ACTIONS, ACTORS, RESULTS } from "@/lib/audit/entries"
import { type AuditFilters, isAuditNarrowed, NO_AUDIT_FILTERS } from "@/lib/audit/filters"
import { RANGES } from "@/lib/events/filters"

const WHO: FilterChoice[] = [{ label: "Anyone", value: null }, ...ACTORS]

const WHAT: FilterChoice[] = [
  { label: "Any action", value: null },
  ...Object.entries(ACTIONS).map(([value, label]) => ({ label, value })),
]

const HOW: FilterChoice[] = [{ label: "Any result", value: null }, ...RESULTS]

const TIMES: FilterChoice[] = [
  { label: "Any time", value: null },
  ...RANGES.map((range) => ({ label: range.label, value: range.value })),
]

/**
 * The values of a filter, and the one that the address names if it is none of them, which the
 * API refuses and the page says so.
 */
function withChosen(choices: FilterChoice[], chosen: string | null): FilterChoice[] {
  return chosen === null || choices.some((choice) => choice.value === chosen)
    ? choices
    : [...choices, { label: chosen, value: chosen }]
}

/** What stands above the audit log: its filters. */
export function AuditToolbar({
  filters,
  narrow,
}: {
  filters: AuditFilters
  narrow: (change: Partial<AuditFilters>) => void
}) {
  return (
    <div role="group" aria-label="Filters" className="flex flex-wrap items-center gap-2">
      <Filter
        label="Who"
        choices={withChosen(WHO, filters.actorType)}
        value={filters.actorType}
        onChange={(actorType) => narrow({ actorType })}
      />
      <Filter
        label="Action"
        choices={withChosen(WHAT, filters.action)}
        value={filters.action}
        onChange={(action) => narrow({ action })}
      />
      <Filter
        label="Result"
        choices={withChosen(HOW, filters.result)}
        value={filters.result}
        onChange={(result) => narrow({ result })}
      />
      <Filter
        label="Time"
        choices={TIMES}
        value={filters.range}
        onChange={(range) => narrow({ range: range as AuditFilters["range"] })}
      />
      {isAuditNarrowed(filters) ? (
        <Button variant="ghost" size="sm" onClick={() => narrow(NO_AUDIT_FILTERS)}>
          <XIcon aria-hidden="true" />
          Clear filters
        </Button>
      ) : null}
    </div>
  )
}
