import { SAVING, TRANSFER } from './importRows'

/** The options of a category field before the categories. */
export const KIND_OPTIONS = (
  <>
    <option value={TRANSFER}>Umbuchung (zählt nicht)</option>
    <option value={SAVING}>Sparen (zählt als Sparen)</option>
  </>
)
