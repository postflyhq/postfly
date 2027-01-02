"use client"

import { useEffect, useState } from "react"

/**
 * The value once it has stayed the same for a while: what was typed, when the typing stops. The
 * first value is there at once.
 *
 * @param value a text or a number, which two looks can tell apart as the same
 * @param delay how long it has to stay the same, in milliseconds
 */
export function useSettled<T extends string | number>(value: T, delay: number): T {
  const [settled, setSettled] = useState(value)
  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), delay)
    return () => clearTimeout(timer)
  }, [value, delay])
  return settled
}
