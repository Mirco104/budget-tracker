/** R112: short name of a bank on its color; without a bank grey. */
export function BankMark({ shortName, color }: { shortName: string; color: number | null }) {
  return (
    <span className={color === null ? 'bank-mark' : `bank-mark bank-color-${color}`} aria-hidden="true">
      {shortName}
    </span>
  )
}
