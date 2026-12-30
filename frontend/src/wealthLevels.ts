import type { WealthLevel } from './api/types'

/** R71: the three precisions of the wealth part with their name (display texts only). */
export const WEALTH_LEVELS: { level: WealthLevel; name: string; text: string }[] = [
  { level: 'TOTAL', name: 'Gesamtwert', text: 'Einmal im Monat ein Wert je Depot' },
  { level: 'HOLDINGS', name: 'Bestand', text: 'Einmal im Monat Stück und Ø Kaufkurs' },
  { level: 'TRADES', name: 'Käufe', text: 'Jeder Kauf und Verkauf' },
]

/** What a precision shows: from is the first one that has it. */
export const WEALTH_CHECKS: { text: string; from: WealthLevel }[] = [
  { text: 'Vermögen und Verlauf', from: 'TOTAL' },
  { text: 'Aufteilung und Risiko', from: 'HOLDINGS' },
  { text: 'Gewinn und Verlust', from: 'HOLDINGS' },
  { text: 'Jede Transaktion', from: 'TRADES' },
  { text: 'Realisierte Gewinne', from: 'TRADES' },
]

function rank(level: WealthLevel): number {
  return WEALTH_LEVELS.findIndex((l) => l.level === level)
}

/** Whether a precision has what starts with from. */
export function reaches(level: WealthLevel, from: WealthLevel): boolean {
  return rank(level) >= rank(from)
}

export function wealthLevelName(level: WealthLevel): string {
  return WEALTH_LEVELS[rank(level)].name
}

/** What is entered once in a while: the dialog and every button that opens it (R74, R75, R77). */
export const STATE_ACTIONS: Record<WealthLevel, string> = {
  TOTAL: 'Gesamtwert eintragen',
  HOLDINGS: 'Bestand eintragen',
  TRADES: 'Bestand abgleichen',
}

/** R84: what the switch to another precision says; from Gesamtwert upwards the holdings are entered instead. */
export function switchText(from: WealthLevel, to: WealthLevel): string {
  if (to === 'TRADES') {
    return 'Dein letzter Bestand ist der Start, ab jetzt erfasst du Käufe.'
  }
  return from === 'TRADES' ? 'Deine Käufe bleiben gespeichert.' : 'Dein Bestand bleibt gespeichert.'
}

export function switchedMessage(to: WealthLevel): string {
  return `Du verfolgst jetzt „${wealthLevelName(to)}“.`
}
