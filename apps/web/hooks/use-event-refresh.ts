"use client"

import { useQueryClient } from "@tanstack/react-query"
import { useCallback } from "react"

import { $api } from "@/lib/api/query"

/**
 * The way to ask the API again for an event after something was sent again: for the event, for
 * the number of failed deliveries in the sidebar, which a retry and a replay both change, and for
 * the audit log, which notes them.
 */
export function useEventRefresh(eventId: string): () => void {
  const client = useQueryClient()
  return useCallback(() => {
    const event = $api.queryOptions("get", "/api/events/{id}", {
      params: { path: { id: eventId } },
    })
    void client.invalidateQueries({ queryKey: event.queryKey })
    void client.invalidateQueries({ queryKey: ["get", "/api/stats"] })
    void client.invalidateQueries({ queryKey: ["get", "/api/audit-log"] })
  }, [client, eventId])
}
