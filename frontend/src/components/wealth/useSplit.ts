import { useState } from 'react'
import { parseDecimal } from '../../format'
import { useAssets } from '../../api/wealth'
import { useNewAsset } from './useNewAsset'

export interface SplitRow {
  assetId: number
  amount: string
}

type Checked = { shares: { assetId: number; amount: number }[] } | { error: string }

/** The input of "Aufteilung": the rows with their amounts and the asset being added. Kept by the dialog, so it stays. */
export function useSplit(initial: SplitRow[]) {
  const assetQuery = useAssets()
  const assets = assetQuery.data ?? []
  const [rows, setRows] = useState(initial)
  const [adding, setAdding] = useState<boolean | null>(null)
  const newAsset = useNewAsset()
  /** The first amount that is no number; an empty one is none yet. */
  const unreadable = rows.find((r) => r.amount.trim() !== '' && parseDecimal(r.amount) === null)
  const wrong = unreadable ? `Bitte den Betrag von ${assets.find((a) => a.id === unreadable.assetId)?.name ?? 'Anlage'} eintragen, z. B. 1.234,56.` : null
  const sum = rows.reduce((total, row) => total + (parseDecimal(row.amount) ?? 0), 0)
  // R82: without any asset the form is open right away
  const formOpen = adding ?? (assetQuery.isSuccess && assets.length === 0)

  /** What is left of the amount; negative when more is distributed, null while an amount is no number. */
  const rest = (total: number) => (wrong !== null ? null : Math.round((total - sum) * 100) / 100)

  function check(total: number): Checked {
    if (formOpen && newAsset.touched) {
      return { error: 'Bitte zuerst die neue Anlage anlegen.' }
    }
    // An unreadable amount must not take the asset out
    if (wrong !== null) {
      return { error: wrong }
    }
    if ((rest(total) ?? 0) < 0) {
      return { error: 'Es ist mehr verteilt als der Betrag.' }
    }
    return {
      shares: rows.map((r) => ({ assetId: r.assetId, amount: parseDecimal(r.amount) ?? 0 })).filter((s) => s.amount > 0),
    }
  }

  return { assets, rows, setRows, formOpen, setAdding, newAsset, rest, wrong, check }
}

export type Split = ReturnType<typeof useSplit>
