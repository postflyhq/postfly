"use client"

import { createColumnHelper } from "@tanstack/react-table"
import Link from "next/link"

import { type DataColumn, tableParts } from "@/components/data-table"
import { AuditResultBadge } from "@/components/settings/audit-result-badge"
import { actionLabel, actorOf, type AuditEntry, targetLabel, targetPath } from "@/lib/audit/entries"
import { formatTime } from "@/lib/format"

/** An entry of the audit log, with the time to write its own by. */
export interface AuditRow {
  entry: AuditEntry
  now: number
}

const column = createColumnHelper<typeof tableParts, AuditRow>()

/** The columns of the audit log. A constant, as the columns of every list are. */
export const AUDIT_COLUMNS: DataColumn<AuditRow>[] = column.columns([
  column.display({
    id: "at",
    header: "Time",
    // A cell of a table keeps its words on one line. On a phone the date and the time are two
    // lines, and so is a long action, so that the result stays in view.
    meta: { className: "whitespace-normal tabular-nums sm:whitespace-nowrap" },
    cell: ({ row }) => {
      const { entry, now } = row.original
      return (
        <time dateTime={entry.at} title={entry.at}>
          {formatTime(entry.at, now)}
        </time>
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
    id: "action",
    header: "Action",
    meta: { className: "whitespace-normal" },
    cell: ({ row }) => {
      const { entry } = row.original
      const { action, details } = entry
      return (
        <span className="grid">
          <span>{actionLabel(action)}</span>
          {/* Who did it, where a phone has no column for that: as narrow as keeps the result
              in view on a small phone. */}
          <span
            className="max-w-28 truncate text-xs text-muted-foreground sm:hidden"
            title={actorOf(entry)}
          >
            {actorOf(entry)}
          </span>
          {/* What a refused read asked for: the name of its operation in the API. */}
          {details.operation && action === "read" ? (
            <code className="font-mono text-xs text-muted-foreground">{details.operation}</code>
          ) : null}
        </span>
      )
    },
  }),
  column.display({
    id: "target",
    header: "Target",
    meta: { className: "hidden whitespace-nowrap md:table-cell" },
    cell: ({ row }) => {
      const label = targetLabel(row.original.entry)
      const href = targetPath(row.original.entry)
      if (label === null) {
        return <span className="text-muted-foreground">None</span>
      }
      return href === null ? (
        <span title={row.original.entry.targetId ?? undefined}>{label}</span>
      ) : (
        <Link
          href={href}
          title={row.original.entry.targetId ?? undefined}
          className="text-orange-700 underline-offset-4 hover:underline dark:text-orange-400"
        >
          {label}
        </Link>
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
