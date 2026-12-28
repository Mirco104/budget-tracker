import { parseDecimal } from '../../format'
import type { UnitsLine } from './UnitsTable'

/** The name of the input for the units of an asset, to lead there. */
export const unitsField = (assetId: number) => `units-${assetId}`

/** The units of every purchase; at the first one that is missing or no number it leads to the field and says so. */
export function readUnits<T extends Pick<UnitsLine, 'assetId' | 'assetName'>>(
  lines: T[],
  typed: Record<number, string>,
): { units: number[] } | { error: string } {
  const units: number[] = []
  for (const line of lines) {
    const value = parseDecimal(typed[line.assetId] ?? '')
    if (value === null || value <= 0) {
      document.getElementsByName(unitsField(line.assetId))[0]?.focus()
      return { error: `Bitte die Stück von ${line.assetName} eintragen, z. B. 12,5.` }
    }
    units.push(value)
  }
  return { units }
}
