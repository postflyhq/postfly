"use client"

import { useAddressFilters } from "@/hooks/use-address-filters"
import { type AuditFilters, auditFiltersIn, auditSearchOf } from "@/lib/audit/filters"

/** The filters of the audit log, which are in the address of the page (`useAddressFilters`). */
export function useAuditFilters(): [AuditFilters, (change: Partial<AuditFilters>) => void] {
  return useAddressFilters(auditFiltersIn, auditSearchOf)
}
