import { useMe } from './api/auth'
import type { WealthLevel } from './api/types'

/** R71: the precision of the signed-in user; it decides what the wealth part asks for and shows. */
export function useWealthLevel(): WealthLevel {
  return useMe().data?.wealthLevel ?? 'HOLDINGS'
}
