import { useState } from 'react'
import { useMonthView } from '../api/notifications'
import { formatMonthName, formatSigned } from '../format'

/**
 * Decision 59 (27h): a past month shows its surplus or shortfall (P10) like the other cards; open it shows per account
 * the change of the balance. A leftover assigned before section 31 names its saving goal (R99).
 */
export function ClosedMonthCard({ month }: { month: string }) {
  const view = useMonthView(month, true)
  const [open, setOpen] = useState(false)

  if (!view.data) {
    return null
  }
  const data = view.data
  const surplus = data.leftover >= 0
  return (
    <section className={open ? 'summary-row open' : 'summary-row'} aria-label={surplus ? 'Überschuss' : 'Fehlbetrag'}>
      <button type="button" className="summary-head" aria-expanded={open} onClick={() => setOpen((v) => !v)}>
        <span className="summary-label">
          {surplus ? 'Überschuss' : 'Fehlbetrag'} im {formatMonthName(month)}
        </span>
        <span className={surplus ? 'summary-value income' : 'summary-value over'}>{formatSigned(data.leftover)}</span>
        {data.savingGoalName && <span className="summary-note">dem Sparziel „{data.savingGoalName}“ zugeordnet</span>}
        <span className="summary-chevron" aria-hidden="true">
          {open ? '▴' : '▾'}
        </span>
      </button>
      {open && (
        <div className="summary-body">
          <ul className="budget-list">
            {data.accounts.map((account) => (
              <li key={account.accountId} className="budget-item">
                <div className="budget-head">
                  <span className="budget-name">{account.name}</span>
                  <span className={account.change < 0 ? 'budget-amount over' : 'budget-amount'}>
                    {formatSigned(account.change)}
                  </span>
                </div>
              </li>
            ))}
          </ul>
        </div>
      )}
    </section>
  )
}
