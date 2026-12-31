"use client"

import { useSearchParams } from "next/navigation"
import { useCallback, useMemo } from "react"

/**
 * The filters of a list, which are in the address of the page, and the way to change them.
 *
 * A change rewrites the address in place (`history.replaceState`, which Next.js passes on to
 * `useSearchParams`): the way back leads off the list, not through every filter that was
 * tried. A component that uses this is inside a `Suspense`, as `useSearchParams` asks for in
 * a page that is built ahead.
 *
 * @param read the filters that a query string names. A constant, as is `write`.
 * @param write the query string of filters, with its question mark, or nothing for none
 */
export function useAddressFilters<Filters extends object>(
  read: (params: URLSearchParams) => Filters,
  write: (filters: Filters) => string
): [Filters, (change: Partial<Filters>) => void] {
  const search = useSearchParams().toString()
  const filters = useMemo(() => read(new URLSearchParams(search)), [read, search])
  const narrow = useCallback(
    (change: Partial<Filters>) => {
      const now = read(new URLSearchParams(window.location.search))
      // With the path: an address of nothing at all would keep the query string that is there.
      window.history.replaceState(null, "", window.location.pathname + write({ ...now, ...change }))
    },
    [read, write]
  )
  return [filters, narrow]
}
