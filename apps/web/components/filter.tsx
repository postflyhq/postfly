"use client"

import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@workspace/ui/components/select"

/** One of the values of a filter. `null` stands for "do not narrow by this". */
export interface FilterChoice {
  label: string
  value: string | null
}

/** A filter of a list, with a few values to choose from. */
export function Filter({
  label,
  choices,
  value,
  onChange,
}: {
  label: string
  choices: FilterChoice[]
  value: string | null
  onChange: (value: string | null) => void
}) {
  return (
    <Select items={choices} value={value} onValueChange={onChange}>
      <SelectTrigger aria-label={label} size="sm" className="max-w-56">
        <SelectValue />
      </SelectTrigger>
      <SelectContent>
        {choices.map((choice) => (
          <SelectItem key={choice.value ?? ""} value={choice.value}>
            {choice.label}
          </SelectItem>
        ))}
      </SelectContent>
    </Select>
  )
}
