"use client"

import { keepPreviousData } from "@tanstack/react-query"
import { ChevronLeftIcon, ChevronRightIcon, ScrollTextIcon, SearchXIcon } from "lucide-react"
import { useMemo, useState } from "react"

import { Button } from "@workspace/ui/components/button"
import { Skeleton } from "@workspace/ui/components/skeleton"

import { DataTable } from "@/components/data-table"
import { Nothing } from "@/components/nothing"
import { Problem } from "@/components/problem"
import { AUDIT_COLUMNS, type AuditRow } from "@/components/settings/audit-columns"
import { AuditToolbar } from "@/components/settings/audit-toolbar"
import { useAuditFilters } from "@/hooks/use-audit-filters"
import { useMinute } from "@/hooks/use-minute"
import { apiProblem } from "@/lib/api/errors"
import { $api } from "@/lib/api/query"
import { auditQueryOf, auditSearchOf, isAuditNarrowed, NO_AUDIT_FILTERS } from "@/lib/audit/filters"

const BARS = ["w-full", "w-11/12", "w-full", "w-10/12", "w-full", "w-9/12"]

/** Gray bars in the place of the audit log, until the API has answered. */
export function AuditListSkeleton() {
  return (
    <div role="status" aria-label="Loading the activity" className="grid gap-3 pt-2">
      {BARS.map((width, index) => (
        <Skeleton key={index} className={`h-6 ${width}`} />
      ))}
    </div>
  )
}

const rowId = (row: AuditRow) => row.entry.id

/** The audit log: what was done through the API, the newest first, a page at a time. */
export function AuditList() {
  const [filters, narrow] = useAuditFilters()
  const minute = useMinute()
  const search = auditSearchOf(filters)

  // The places where the pages began that were gone through, as in the list of events.
  const [trail, setTrail] = useState<{ search: string; cursors: string[] }>({
    search,
    cursors: [],
  })
  const cursors = trail.search === search ? trail.cursors : []
  const cursor = cursors.at(-1) ?? null

  const entries = $api.useQuery(
    "get",
    "/api/audit-log",
    { params: { query: auditQueryOf(filters, minute, cursor) } },
    {
      // What the API refused, such as a result that is none, it would refuse again.
      refetchOnWindowFocus: (query) => !apiProblem(query.state.error),
      placeholderData: keepPreviousData,
    }
  )

  const page = entries.data
  const rows = useMemo<AuditRow[]>(
    () => (page?.items ?? []).map((entry) => ({ entry, now: minute })),
    [page, minute]
  )
  const clear = () => narrow(NO_AUDIT_FILTERS)

  return (
    <div className="grid gap-4">
      <AuditToolbar filters={filters} narrow={narrow} />
      {page === undefined ? (
        entries.isError ? (
          <Problem error={entries.error} onRetry={() => void entries.refetch()}>
            {isAuditNarrowed(filters) ? (
              <Button variant="outline" size="sm" onClick={clear}>
                Clear filters
              </Button>
            ) : null}
          </Problem>
        ) : (
          <AuditListSkeleton />
        )
      ) : rows.length === 0 ? (
        cursor ? (
          <Nothing
            icon={<SearchXIcon />}
            title="No older entries"
            description="The entries that were here are gone."
          >
            <Button variant="outline" size="sm" onClick={() => setTrail({ search, cursors: [] })}>
              Back to the newest
            </Button>
          </Nothing>
        ) : isAuditNarrowed(filters) ? (
          <Nothing
            icon={<SearchXIcon />}
            title="No entries match"
            description="Nothing that was done fits these filters."
          >
            <Button variant="outline" size="sm" onClick={clear}>
              Clear filters
            </Button>
          </Nothing>
        ) : (
          <Nothing
            icon={<ScrollTextIcon />}
            title="Nothing was done yet"
            description="What a user or an API key does through the API shows up here."
          />
        )
      ) : (
        <>
          <DataTable
            label="Activity"
            columns={AUDIT_COLUMNS}
            rows={rows}
            rowId={rowId}
            stale={entries.isPlaceholderData}
          />
          {cursors.length > 0 || page.nextCursor ? (
            <nav aria-label="Pages of the list" className="flex items-center justify-end gap-2">
              <Button
                variant="outline"
                size="sm"
                disabled={cursors.length === 0 || entries.isPlaceholderData}
                onClick={() => setTrail({ search, cursors: cursors.slice(0, -1) })}
              >
                <ChevronLeftIcon aria-hidden="true" />
                Newer
              </Button>
              <Button
                variant="outline"
                size="sm"
                disabled={!page.nextCursor || entries.isPlaceholderData}
                onClick={() => {
                  if (page.nextCursor) {
                    setTrail({ search, cursors: [...cursors, page.nextCursor] })
                  }
                }}
              >
                Older
                <ChevronRightIcon aria-hidden="true" />
              </Button>
            </nav>
          ) : null}
        </>
      )}
    </div>
  )
}
