import type { AccountIconName } from '../../api/types'

const PATHS: Record<AccountIconName, string> = {
  CARD: 'M3 6h18v12H3zM3 10h18',
  SAFE: 'M4 5h16v14H4zM12 9v6M9 12h6',
  HOME: 'M3 11 12 4l9 7v9H3z',
  CASH: 'M3 7h18v10H3zM12 10v4',
  BANK: 'M3 10h18M5 10v8M12 10v8M19 10v8M3 21h18M12 3 3 8h18z',
  CHART: 'M3 17l6-6 4 4 8-8',
}

/** R113: line icon of an account, drawn in the current text color. */
export function AccountIcon({ name, size = 20 }: { name: AccountIconName; size?: number }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth={2}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      <path d={PATHS[name]} />
    </svg>
  )
}
