"use client"

import { createColumnHelper } from "@tanstack/react-table"
import { RotateCwIcon } from "lucide-react"
import Link from "next/link"

import { Button } from "@workspace/ui/components/button"
import { Skeleton } from "@workspace/ui/components/skeleton"

import { type DataColumn, tableParts } from "@/components/data-table"
import { useDestination } from "@/components/deliveries/use-destination"
import { DestinationStatus } from "@/components/destinations/destination-status"
import { TEXT_LINK } from "@/components/guide-link"
import type { components } from "@/lib/api/schema"
import { type FailureGroup, groupWords } from "@/lib/deliveries/diagnosis"
import { calledBy } from "@/lib/deliveries/failed"
import { formatTime } from "@/lib/format"
import { destinationPath } from "@/lib/navigation"

export type AtDestination = components["schemas"]["AtDestination"]

/** A row of the list: the deliveries that failed at one destination. */
export interface FailedRow {
  failed: AtDestination
  /** The current time, to the minute, to know the current year by. */
  now: number
  /** Asks whether to retry them. */
  ask: (failed: AtDestination) => void
  /** Why they failed, in groups, or `undefined` if that is not known. */
  groups: FailureGroup[] | undefined
  /** Whether the groups are on their way for the first time. */
  groupsLoading: boolean
}

const column = createColumnHelper<typeof tableParts, FailedRow>()

function DestinationName({ id }: { id: string }) {
  const destination = useDestination(id)
  if (destination === undefined) {
    // Not "unknown": the name is on its way.
    return <span className="text-muted-foreground">…</span>
  }
  return destination === null ? (
    <span className="text-muted-foreground" title={id}>
      Unknown destination
    </span>
  ) : (
    <Link
      href={destinationPath(id)}
      // Narrow enough on a phone for the button of the row to stay in view.
      className={`block max-w-36 truncate font-medium sm:max-w-64 ${TEXT_LINK}`}
      title={destination.name}
    >
      {destination.name}
    </Link>
  )
}

/** Why the deliveries of a row failed: a line for each group, the largest first. */
function Why({ row }: { row: FailedRow }) {
  const id = row.failed.destinationId
  const destination = useDestination(id)
  const called = calledBy(destination, id)
  if (row.groups === undefined) {
    return row.groupsLoading ? (
      <div role="status" aria-label={`Loading why the deliveries to ${called} failed`}>
        <Skeleton className="h-3 w-24" />
      </div>
    ) : null
  }
  if (row.groups.length === 0) {
    return null
  }
  return (
    <ul
      aria-label={`Why the deliveries to ${called} failed`}
      // As narrow as the name, and in lines of their own, so that the row fits a phone.
      className="grid max-w-36 gap-0.5 text-xs whitespace-normal sm:max-w-64"
    >
      {row.groups.map((group) => {
        const { what, about } = groupWords(group)
        return (
          <li key={group.category}>
            {what}
            <span className="text-muted-foreground">, {about}</span>
          </li>
        )
      })}
    </ul>
  )
}

function Status({ id }: { id: string }) {
  const destination = useDestination(id)
  return destination ? <DestinationStatus paused={destination.paused} /> : null
}

function Moment({ at, now }: { at: string; now: number }) {
  return (
    <time dateTime={at} title={at}>
      {formatTime(at, now)}
    </time>
  )
}

function RetryButton({ row }: { row: FailedRow }) {
  const id = row.failed.destinationId
  const destination = useDestination(id)
  return (
    <Button variant="outline" size="sm" onClick={() => row.ask(row.failed)}>
      <RotateCwIcon aria-hidden="true" />
      Retry
      <span className="sr-only"> the failed deliveries to {calledBy(destination, id)}</span>
    </Button>
  )
}

/** The columns of the list of failed deliveries. A constant, as the table asks for. */
export const FAILED_COLUMNS: DataColumn<FailedRow>[] = column.columns([
  column.display({
    id: "destination",
    header: "Destination",
    cell: ({ row }) => (
      <div className="grid gap-1">
        <DestinationName id={row.original.failed.destinationId} />
        <Why row={row.original} />
      </div>
    ),
  }),
  column.display({
    id: "status",
    header: "Status",
    meta: { className: "hidden sm:table-cell" },
    cell: ({ row }) => <Status id={row.original.failed.destinationId} />,
  }),
  column.display({
    id: "count",
    header: "Failed",
    meta: { className: "text-right tabular-nums" },
    cell: ({ row }) => row.original.failed.count,
  }),
  column.display({
    id: "last",
    header: "Last failed",
    meta: { className: "hidden whitespace-nowrap tabular-nums sm:table-cell" },
    cell: ({ row }) => <Moment at={row.original.failed.lastFailedAt} now={row.original.now} />,
  }),
  column.display({
    id: "first",
    header: "First failed",
    meta: { className: "hidden whitespace-nowrap tabular-nums md:table-cell" },
    cell: ({ row }) => <Moment at={row.original.failed.firstFailedAt} now={row.original.now} />,
  }),
  column.display({
    id: "retry",
    header: () => <span className="sr-only">Retry</span>,
    meta: { className: "text-right" },
    cell: ({ row }) => <RetryButton row={row.original} />,
  }),
])
