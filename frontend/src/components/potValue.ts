/** R90, R91: the values of the selections "Bezahlt aus" and "Für": a term, a reserve or a saving goal; '' is none. */
export const goalValue = (id: number) => `G:${id}`
export const reserveValue = (itemKey: string) => `R:${itemKey}`
export const termValue = (itemId: number, date: string) => `T:${itemId}|${date}`

/** What a value stands for, as the fields of the request. */
export function potInput(value: string): { savingGoalId?: number; reserveItemKey?: string; replaces?: { itemId: number; date: string } } {
  const rest = value.slice(2)
  switch (value[0]) {
    case 'G':
      return { savingGoalId: Number(rest) }
    case 'R':
      return { reserveItemKey: rest }
    case 'T': {
      const [itemId, date] = rest.split('|')
      return { replaces: { itemId: Number(itemId), date } }
    }
    default:
      return {}
  }
}
