import { Segmented } from '../ui/Segmented'

const LEVELS = [1, 2, 3, 4, 5, 6, 7].map((level) => ({ value: String(level), label: String(level) }))

/** R56: choose the SRI 1 to 7. */
export function SriPicker({ value, onChange }: { value: number; onChange: (value: number) => void }) {
  return (
    <Segmented
      label="Risikoklasse (SRI)"
      className="sri-picker"
      options={LEVELS}
      value={String(value)}
      onChange={(next) => onChange(Number(next))}
    />
  )
}
