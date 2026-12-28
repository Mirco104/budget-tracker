import type { WealthLevel } from '../../api/types'
import { reaches, WEALTH_CHECKS, WEALTH_LEVELS } from '../../wealthLevels'

/** R71: the three precisions as cards with what each of them shows. */
export function WealthLevelChoice({ value, onChange, disabled = false }: {
  value: WealthLevel
  onChange: (level: WealthLevel) => void
  disabled?: boolean
}) {
  return (
    <fieldset className="w-levels" aria-label="Genauigkeit">
      {WEALTH_LEVELS.map(({ level, name, text }) => (
        <label key={level}>
          <span className="w-level-name">
            <input
              type="radio"
              name="wealth-level"
              aria-label={name}
              checked={value === level}
              disabled={disabled}
              onChange={() => onChange(level)}
            />
            {name}
            {level === 'HOLDINGS' && <span className="w-badge blue">Empfohlen</span>}
          </span>
          <span className="hint">{text}</span>
          <ul className="stage-checks">
            {WEALTH_CHECKS.map((check) => {
              const has = reaches(level, check.from)
              return (
                <li key={check.text} className={has ? 'yes' : 'no'}>
                  <span className="mark" aria-hidden="true">
                    {has ? '✓' : '–'}
                  </span>
                  <span>
                    <span className="visually-hidden">{has ? 'Enthalten: ' : 'Nicht enthalten: '}</span>
                    {check.text}
                  </span>
                </li>
              )
            })}
          </ul>
        </label>
      ))}
    </fieldset>
  )
}
