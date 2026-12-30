import { useState } from 'react'
import { ApiError, errorText } from '../../api/client'
import { useCreateAsset, useQuoteLookup, useQuoteSources } from '../../api/wealth'
import { draftError, draftFields, newDraft, type AssetDraft } from './assetDraft'

/** Decision 127: notice says that the asset existed already. */
export type NewAssetResult = { id: number; notice: string | null } | { error: string }

/** Decision 126: the draft of "+ Neue Anlage" inside another dialog; save() creates the asset. */
export function useNewAsset() {
  const sources = useQuoteSources().data
  const create = useCreateAsset()
  const [draft, setDraft] = useState<AssetDraft>(() => newDraft(sources))
  const found = useQuoteLookup(draft.mode === 'AUTO' ? (draft.hit?.key ?? null) : null).isSuccess

  async function save(): Promise<NewAssetResult> {
    const missing = draftError(draft, found)
    if (missing) {
      return { error: missing }
    }
    try {
      const created = await create.mutateAsync({
        ...draftFields(draft),
        depotAccountId: null,
        openingUnits: null,
        openingPrice: null,
        openingDate: null,
        price: null,
      })
      setDraft(newDraft(sources))
      return { id: created.position.id, notice: null }
    } catch (e: unknown) {
      // Decision 127: an asset with the same ISIN, symbol or source is the existing one
      if (e instanceof ApiError && e.problem.status === 409 && e.problem.existingId != null) {
        setDraft(newDraft(sources))
        return { id: e.problem.existingId, notice: e.problem.detail ?? null }
      }
      return { error: errorText(e, 'Speichern fehlgeschlagen.') }
    }
  }

  return {
    draft,
    setDraft,
    save,
    busy: create.isPending,
    /** The user has entered something that would be lost. */
    touched: draft.name.trim() !== '' || draft.code.trim() !== '' || draft.query.trim() !== '' || draft.hit !== null,
    reset: () => setDraft(newDraft(sources)),
  }
}

export type NewAssetDraft = ReturnType<typeof useNewAsset>
