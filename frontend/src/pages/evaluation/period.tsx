import { formatMonth, shiftMonth } from '../../format'
import { periodLabel, type PeriodChoice } from './periodChoice'

export function PeriodPicker({ choice }: { choice: PeriodChoice }) {
  const { current, choices, preset, custom, setCustom, period, complete, choose } = choice
  return (
    <>
      <div className="filters">
        <div className="chips" role="group" aria-label="Zeitraum">
          {choices.map((option) => (
            <button
              key={option.value}
              type="button"
              className="chip plain"
              aria-pressed={preset === option.value}
              onClick={() => choose(option.value)}
            >
              {option.label}
            </button>
          ))}
        </div>
        {preset === 'custom' && (
          <div className="period-fields">
            <label className="field">
              Von
              <input
                type="month"
                value={custom.from}
                max={shiftMonth(current, -1)}
                onChange={(e) => setCustom({ ...custom, from: e.target.value })}
              />
            </label>
            <label className="field">
              Bis
              <input
                type="month"
                value={custom.to}
                max={current}
                onChange={(e) => setCustom({ ...custom, to: e.target.value })}
              />
            </label>
          </div>
        )}
        {complete && <p className="hint period-summary">{periodLabel(period)}</p>}
        {/* Ticket #244: the current month can be evaluated, its numbers are not final yet */}
        {complete && period.to >= current && (
          <p className="hint" role="status">
            {formatMonth(current)} läuft noch; seine Zahlen sind vorläufig.
          </p>
        )}
      </div>
      {!complete && <p className="hint">Bitte „Von“ und „Bis“ vollständig angeben.</p>}
    </>
  )
}

/** R14: names the months that count when the period starts before the first booking, or that none counts. */
export function CountedMonthsHint({ months, requested, first }: { months: number; requested: number; first: string | null }) {
  if (months === 0) {
    return (
      <p className="hint">
        In diesem Zeitraum gibt es noch keinen Monat mit Buchungen. Gezählt wird ab dem Monat der ersten Buchung.
      </p>
    )
  }
  if (months < requested && first) {
    return (
      <p className="hint">
        Es zählen {months === 1 ? '1 Monat' : `${months} Monate`} von {requested}, weil es erst ab {formatMonth(first)}{' '}
        Buchungen gibt.
      </p>
    )
  }
  return null
}

