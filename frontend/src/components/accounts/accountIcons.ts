import type { AccountIconName, AccountRole } from '../../api/types'

/** R113: the icons to choose from. */
export const ACCOUNT_ICONS: { name: AccountIconName; label: string }[] = [
  { name: 'CARD', label: 'Karte' },
  { name: 'SAFE', label: 'Tresor' },
  { name: 'HOME', label: 'Haus' },
  { name: 'CASH', label: 'Bargeld' },
  { name: 'BANK', label: 'Gebäude' },
  { name: 'CHART', label: 'Kurve' },
]

/** R113: the chosen icon, else the one of the Kontoart. */
export function iconOf(account: { icon?: AccountIconName | null; role: AccountRole }): AccountIconName {
  return account.icon ?? (account.role === 'DEPOT' ? 'CHART' : account.role === 'SAVINGS' ? 'SAFE' : 'CARD')
}
