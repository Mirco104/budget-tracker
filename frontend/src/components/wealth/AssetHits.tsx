import type { RefObject } from 'react'
import { useAssetSearch, type AssetFound } from '../../api/wealth'
import { useDebounced } from '../../useDebounced'
import { assetClassLabel } from './labels'

/** What the user has typed since the dialog opened or a hit was chosen, and in which field; null for nothing. */
export type TypedSearch = { by: 'code' | 'name'; text: string } | null

/** A name costs one of only five searches a minute (R108), so it waits longer for the end of the word. */
const PAUSE = { code: 400, name: 800 }
/** As in the backend (FigiMatch): a shorter text is not searched. */
const MIN = { code: 2, name: 3 }

/** The hits may open behind the buttons of the dialog (jsdom has no scrollIntoView). */
function show(list: HTMLElement | null) {
  list?.scrollIntoView?.({ block: 'nearest' })
}

/** R108: the assets for a typed ISIN, WKN, symbol or name, below the field, like the hits of the quote source. */
export function AssetHits({ typed, by, input, onChoose }: {
  typed: TypedSearch
  by: 'code' | 'name'
  /** The field typed in; it gets the focus back when the button that had it is gone. */
  input: RefObject<HTMLInputElement | null>
  onChoose: (found: AssetFound) => void
}) {
  const text = typed?.by === by ? typed.text.trim() : ''
  const asked = useDebounced(text, PAUSE[by])
  const search = useAssetSearch(by, asked, asked.length >= MIN[by])
  // The hits of an older text would set a wrong code
  if (text === '' || asked !== text) {
    return null
  }
  if (search.isError) {
    return (
      <div className="w-row">
        <span className="hint">Suche gerade nicht möglich.</span>
        <button
          type="button"
          className="mini"
          disabled={search.isFetching}
          onClick={() => {
            input.current?.focus()
            void search.refetch()
          }}
        >
          Erneut suchen
        </button>
      </div>
    )
  }
  // Null when nothing was asked, e.g. for an ISIN that is not complete
  if (search.data == null) {
    return null
  }
  if (search.data.length === 0) {
    return <span className="hint">Kein Treffer.</span>
  }
  return (
    <ul ref={show} className="w-hits" aria-label="Treffer">
      {search.data.map((found) => (
        <li key={`${found.name} ${found.assetClass}`}>
          <button
            type="button"
            className="w-hit"
            onClick={() => {
              onChoose(found)
              input.current?.focus()
            }}
          >
            <span className="t">{found.name}</span>
            <span className="m">{[found.assetClass && assetClassLabel(found.assetClass), found.code].filter(Boolean).join(' · ')}</span>
          </button>
        </li>
      ))}
    </ul>
  )
}
