import { InfoTip } from '../ui/InfoTip'
import { Segmented } from '../ui/Segmented'

const NONE = 'none'
const LEVELS = [
  ...[1, 2, 3, 4, 5, 6, 7].map((level) => ({ value: String(level), label: String(level) })),
  { value: NONE, label: 'Keine' },
]

/** R56: choose the SRI 1 to 7, or none (decision 141). note says where the value comes from. */
export function SriPicker({ value, note = '', onChange }: { value: number | null; note?: string; onChange: (value: number | null) => void }) {
  return (
    <>
      <span>
        Risikoklasse (SRI, optional){value === null ? '' : note}{' '}
        <InfoTip label="Risikoklasse (SRI)">Steht im Basisinformationsblatt der Anlage: 1 ist das kleinste Risiko, 7 das größte.</InfoTip>
      </span>
      <Segmented
        label="Risikoklasse (SRI)"
        className="sri-picker"
        options={LEVELS}
        value={value === null ? NONE : String(value)}
        onChange={(next) => onChange(next === NONE ? null : Number(next))}
      />
    </>
  )
}
