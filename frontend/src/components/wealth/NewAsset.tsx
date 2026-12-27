import { AssetFields } from './AssetFields'
import type { NewAssetDraft } from './useNewAsset'

/**
 * Decision 126: a new asset right in the dialog that needs one ("Kauf oder Verkauf", a savings plan, a one-time
 * investment); "Anlage anlegen" saves it, then the dialog goes on with it.
 */
export function NewAsset({
  newAsset,
  onSave,
  onCancel,
}: {
  newAsset: NewAssetDraft
  onSave: () => void
  onCancel?: () => void
}) {
  return (
    <div className="card w-new-asset" role="group" aria-label="Neue Anlage">
      <strong>Neue Anlage</strong>
      <AssetFields draft={newAsset.draft} onChange={newAsset.setDraft} />
      <div className="dialog-buttons">
        {onCancel && (
          <button type="button" onClick={onCancel}>
            Abbrechen
          </button>
        )}
        <button type="button" disabled={newAsset.busy} onClick={onSave}>
          Anlage anlegen
        </button>
      </div>
    </div>
  )
}
