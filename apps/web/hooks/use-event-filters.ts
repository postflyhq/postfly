"use client"

import { useAddressFilters } from "@/hooks/use-address-filters"
import { type EventFilters, filtersIn, searchOf } from "@/lib/events/filters"

/** The filters of the list of events, which are in the address of the page (`useAddressFilters`). */
export function useEventFilters(): [EventFilters, (change: Partial<EventFilters>) => void] {
  return useAddressFilters(filtersIn, searchOf)
}
