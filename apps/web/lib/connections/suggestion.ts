import type { components } from "../api/schema"
import type { ConnectionForm } from "./form"
import { fieldsOf, type RuleRow } from "./rules"

export type FilterDescription = components["schemas"]["FilterDescription"]
export type FilterSuggestion = components["schemas"]["FilterSuggestionView"]

/**
 * The form with the rules of a suggestion in the place of its own. Each rule has a row that shows
 * it as a rule of the API is shown, and it is sent as it came until its row is changed. The rows
 * have keys that no row had, so that every field starts as the suggestion has it. Nothing else of
 * the form changes, and a suggestion that the rules cannot do changes nothing.
 *
 * @param firstKey the key of the first row: one above every key that the form has
 */
export function withSuggestion(
  form: ConnectionForm,
  suggestion: FilterSuggestion,
  firstKey: number
): ConnectionForm {
  if (suggestion.unsupported !== null) {
    return form
  }
  const rules: RuleRow[] = suggestion.filterRules.map((rule, index) => ({
    key: firstKey + index,
    fields: fieldsOf(rule),
    came: rule,
  }))
  return { ...form, rules }
}
