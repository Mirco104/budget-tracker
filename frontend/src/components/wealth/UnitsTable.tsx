import type { PlanShare } from '../../api/wealth'
import { formatEuro } from '../../format'
import { formatUnits } from './labels'
import { unitsField } from './readUnits'

export type UnitsLine = Pick<PlanShare, 'assetId' | 'assetName' | 'amount' | 'aboutUnits'>

/** The units of each purchase from the statement (R65); the estimate is only a hint, never a value. */
export function UnitsTable({ lines, units, onChange }: {
  lines: UnitsLine[]
  units: Record<number, string>
  onChange: (units: Record<number, string>) => void
}) {
  return (
    <table className="w-table">
      <thead>
        <tr>
          <th>Anlage</th>
          <th className="r">Betrag</th>
          <th className="r">Stück</th>
        </tr>
      </thead>
      <tbody>
        {lines.map((line) => (
          <tr key={line.assetId}>
            <td>
              {line.assetName}
              {line.aboutUnits !== null && (
                <>
                  <br />
                  <span className="hint">ca. {formatUnits(line.aboutUnits)}</span>
                </>
              )}
            </td>
            <td className="r num">{formatEuro(line.amount)}</td>
            <td className="r">
              <input
                className="w-units"
                name={unitsField(line.assetId)}
                inputMode="decimal"
                aria-label={`Stück ${line.assetName}`}
                value={units[line.assetId] ?? ''}
                onChange={(e) => onChange({ ...units, [line.assetId]: e.target.value })}
              />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
