import type { FlowReserve } from '../../api/wealth'
import { formatDate, formatEuro } from '../../format'
import { rhythmLabel } from '../../labels'

/** R89: the reserves with their stand; they come from the plan and change there. */
export function ReservesCard({ reserves }: { reserves: FlowReserve[] }) {
  return (
    <section className="card">
      <ul className="w-saving-list">
        {reserves.map((r) => (
          <li key={r.itemKey}>
            <span className="main">
              <strong>{r.name}</strong>
              <span className="hint">
                {rhythmLabel(r.rhythmUnit, r.rhythmCount)}
                {r.nextDue !== null && ` · fällig ${formatDate(r.nextDue)}`}
              </span>
            </span>
            <span className="num">
              <b>{formatEuro(r.saved)}</b> <span className="hint">von {formatEuro(r.amount)}</span>
            </span>
          </li>
        ))}
      </ul>
    </section>
  )
}
