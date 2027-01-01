"use client"

import { createColumnHelper } from "@tanstack/react-table"
import { useMemo } from "react"

import { Skeleton } from "@workspace/ui/components/skeleton"

import { type DataColumn, DataTable, tableParts } from "@/components/data-table"
import { Problem } from "@/components/problem"
import { AuditResultBadge } from "@/components/settings/audit-result-badge"
import { apiProblem } from "@/lib/api/errors"
import { $api } from "@/lib/api/query"
import { actionLabel, actorOf, type AuditEntry, deliveryNumberOf } from "@/lib/audit/entries"
import { type Delivery, storyOf } from "@/lib/deliveries/story"
import { formatTime } from "@/lib/format"

/** As many entries as the page of an event shows: more than an event gets done to it. */
const SHOWN = 50

/** An entry about the event or one of its deliveries, with what its row shows. */
interface ActivityRow {
  entry: AuditEntry
  /** The number of its delivery among those of the event, or `null`. */
  delivery: number | null
  now: number
}

const column = createColumnHelper<typeof tableParts, ActivityRow>()

const COLUMNS: DataColumn<ActivityRow>[] = column.columns([
  column.display({
    id: "at",
    header: "Time",
    meta: { className: "whitespace-normal tabular-nums sm:whitespace-nowrap" },
    cell: ({ row }) => (
      <time dateTime={row.original.entry.at} title={row.original.entry.at}>
        {formatTime(row.original.entry.at, row.original.now)}
      </time>
    ),
  }),
  column.display({
    id: "action",
    header: "Action",
    meta: { className: "whitespace-normal" },
    cell: ({ row }) => {
      const { entry, delivery } = row.original
      return (
        <span className="grid">
          <span>{actionLabel(entry.action)}</span>
          {delivery === null ? null : (
            <span className="text-xs text-muted-foreground">Delivery {delivery}</span>
          )}
          {/* Who did it, where a phone has no column for that: as narrow as keeps the result
              in view on a small phone. */}
          <span
            className="max-w-28 truncate text-xs text-muted-foreground sm:hidden"
            title={actorOf(entry)}
          >
            {actorOf(entry)}
          </span>
        </span>
      )
    },
  }),
  column.display({
    id: "actor",
    header: "Who",
    meta: { className: "hidden sm:table-cell" },
    cell: ({ row }) => {
      const who = actorOf(row.original.entry)
      return (
        <span className="block max-w-60 truncate" title={who}>
          {who}
        </span>
      )
    },
  }),
  column.display({
    id: "result",
    header: "Result",
    meta: { className: "whitespace-nowrap" },
    cell: ({ row }) => <AuditResultBadge result={row.original.entry.result} />,
  }),
])

const rowId = (row: ActivityRow) => row.entry.id

/**
 * What was done to an event and to its deliveries, as the audit log has it: the replays and the
 * retries, by whom, and what came of them. The newest first.
 */
export function EventActivity({
  eventId,
  deliveries,
  now,
}: {
  eventId: string
  deliveries: readonly Delivery[]
  now: number
}) {
  const entries = $api.useQuery(
    "get",
    "/api/audit-log",
    { params: { query: { event: eventId, limit: SHOWN } } },
    { refetchOnWindowFocus: (query) => !apiProblem(query.state.error) }
  )
  const page = entries.data
  const rows = useMemo<ActivityRow[]>(() => {
    const numbers = new Map(storyOf(deliveries).map((step) => [step.delivery.id, step.number]))
    return (page?.items ?? []).map((entry) => ({
      entry,
      delivery: deliveryNumberOf(entry, numbers),
      now,
    }))
  }, [page, deliveries, now])

  if (page === undefined) {
    return entries.isError ? (
      <Problem error={entries.error} onRetry={() => void entries.refetch()} />
    ) : (
      <div role="status" aria-label="Loading the activity of the event" className="grid gap-2">
        <Skeleton className="h-6 w-full" />
        <Skeleton className="h-6 w-10/12" />
      </div>
    )
  }
  if (rows.length === 0) {
    return (
      <p className="text-sm text-muted-foreground">
        Nothing was done to this event yet. A replay and a retry show up here.
      </p>
    )
  }
  return <DataTable label="Activity of the event" columns={COLUMNS} rows={rows} rowId={rowId} />
}
