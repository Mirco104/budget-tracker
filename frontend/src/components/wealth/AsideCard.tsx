import type { AsideRate, SavingsFlow } from '../../api/wealth'
import { formatEuro, formatMonth } from '../../format'
import { rhythmLabel } from '../../labels'
import { ROUTES } from '../../router'

const POT_KINDS = { RESERVE: 'Rücklage', GOAL: 'Sparziel' } as const

/** R80: "Zur Seite legen": the Sparraten that are not invested, and the Spartöpfe (R51) folded below. */
export function AsideCard({ flow, onInvest }: { flow: SavingsFlow; onInvest: (rate: AsideRate) => void }) {
  // A Sparrate with a saving goal fills its Spartopf and counts there, so each amount stands here once
  // unless it is invested from the next month on
  const rates = flow.rateList.filter((r) => r.goalName === null || r.next !== null)
  return (
    <section className="card">
      {rates.length > 0 && (
        <ul className="w-saving-list">
          {rates.map((r) => (
            <li key={r.itemKey}>
              <span className="main">
                <strong>{r.name}</strong>
                <span className="hint">
                  {rhythmLabel(r.rhythmUnit, r.rhythmCount)} vom {r.accountName}
                </span>
                {r.next !== null && (
                  <span className="hint">
                    ab {formatMonth(r.next.from)} in {r.next.depotName ?? r.next.accountName}
                  </span>
                )}
              </span>
              <b className="num">{formatEuro(r.rate)}</b>
              <button type="button" className="mini" aria-label={`${r.name} ${r.next === null ? 'investieren' : 'ändern'}`} onClick={() => onInvest(r)}>
                {r.next === null ? 'Investieren' : 'Ändern'}
              </button>
            </li>
          ))}
        </ul>
      )}
      {flow.potList.length > 0 && (
        <details className="w-fold">
          <summary>
            <span>
              Spartöpfe{' '}
              <span className="hint">
                {flow.potList.length} · {formatEuro(flow.pots)} im Monat
              </span>
            </span>
          </summary>
          <ul className="w-saving-list">
            {flow.potList.map((p) => (
              <li key={p.key}>
                <span className="main">
                  <strong>{p.name}</strong>
                  <span className="hint">
                    {POT_KINDS[p.kind]} · {formatEuro(p.balance)}
                    {p.goal !== null ? ` von ${formatEuro(p.goal)}` : ''}
                  </span>
                </span>
                <b className="num">{formatEuro(p.monthly)}</b>
              </li>
            ))}
          </ul>
          <a href={ROUTES.planning}>im Plan ändern</a>
        </details>
      )}
    </section>
  )
}
