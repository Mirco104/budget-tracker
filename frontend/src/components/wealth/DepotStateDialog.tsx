import type { WealthLevel } from '../../api/types'
import { HoldingsDialog } from './HoldingsDialog'
import { ReconcileDialog } from './ReconcileDialog'
import { TotalsDialog } from './TotalsDialog'

/** The state of all depots as the precision asks for it: a total value, holdings or the reconciliation. */
export function DepotStateDialog({ level, ...props }: {
  level: WealthLevel
  onClose: () => void
  onDone: (message: string) => void
}) {
  if (level === 'TOTAL') {
    return <TotalsDialog {...props} />
  }
  return level === 'HOLDINGS' ? <HoldingsDialog {...props} /> : <ReconcileDialog {...props} />
}
