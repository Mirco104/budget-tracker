import { useId, useState, type MouseEvent } from 'react'
import type { ImportEntry } from '../../api/imports'
import type { Category } from '../../api/types'
import { CategoryIcon } from '../../components/ui/CategoryIcon'
import { CategoryPicker } from '../../components/CategoryPicker'
import { useShowsCategories } from '../../useShowsCategories'
import { formatDate, formatEuro, formatIban, formatSigned } from '../../format'
import { countsTwice, peerText, SAVING, TRANSFER, type Choice, type RowSuggestion } from './importRows'

/**
 * One row of the step Buchungen prüfen: date, description, amount, category, the switch Importieren and the hints of
 * R27, R28, R29 and R30, each as a sentence (decision 107).
 */
export function ImportRow({
  entry,
  choice,
  categories,
  suggested,
  highlighted,
  outsideFilter,
  onJumpToPeer,
  onChange,
  chosen,
  onToggleChosen,
  sameOffer,
}: {
  entry: ImportEntry
  choice: Choice
  categories: Category[]
  suggested: RowSuggestion | null
  /** Shortly true after a jump from the hint of its counterpart. */
  highlighted: boolean
  /** Shown although it does not pass the filters: edited in the list or jumped to (ticket #84). */
  outsideFilter: boolean
  onJumpToPeer: (line: number) => void
  onChange: (choice: Choice) => void
  /** Ticket #136: in the selection mode whether the row is chosen, undefined outside of it. */
  chosen?: boolean
  onToggleChosen?: () => void
  /** Ticket #162: the open rows of the same kind that can get the category just chosen. */
  sameOffer?: { count: number; onApply: () => void; onDismiss: () => void }
}) {
  const description = entry.description ?? ''
  // R35: below stage 4 a row has no category, only its kind
  const withCategories = useShowsCategories()
  const transfer = choice.category === TRANSFER || choice.category === SAVING
  const open = withCategories && choice.selected && choice.category === ''
  // Decision 112: below stage 4 a recognized Umbuchung or Sparen is offered as well, a category is not
  const offered =
    suggested !== null &&
    choice.selected &&
    choice.category === '' &&
    (withCategories || suggested.value === TRANSFER || suggested.value === SAVING)
      ? suggested
      : null
  const selectable = chosen !== undefined && choice.selected
  // R30: the question of a possible duplicate stays until the user answers it or uses the switch
  const asksDuplicate = entry.duplicateOf !== null && !choice.decided

  // Ticket #160: in the selection mode a click anywhere in the row chooses it, except on its own fields and links
  function handleRowClick(event: MouseEvent<HTMLLIElement>) {
    const target = event.target as HTMLElement
    if (selectable && !target.closest('input, select, button, label, a, textarea')) {
      onToggleChosen?.()
    }
  }

  return (
    <li
      id={`import-line-${entry.line}`}
      className={`import-row${choice.selected ? '' : ' unselected'}${open ? ' open' : ''}${highlighted ? ' highlight' : ''}${chosen ? ' chosen' : ''}${selectable ? ' selectable' : ''}`}
      aria-label={description}
      onClick={handleRowClick}
    >
      {chosen !== undefined && (
        <span className="import-pick">
          <input
            type="checkbox"
            className="import-check select"
            aria-label={`${description} auswählen`}
            title="Für „Zuordnen“ auswählen"
            checked={chosen}
            disabled={!choice.selected}
            onChange={onToggleChosen}
          />
        </span>
      )}
      <span className="import-date">{entry.date && formatDate(entry.date)}</span>
      <span className="import-main">
        <span className="import-description">{description}</span>
        <span className="import-hints">
          {outsideFilter && <span className="badge">passt nicht mehr zum Filter</span>}
          {entry.bankCategory && <span className="hint">Kategorie der Bank: {entry.bankCategory}</span>}
          {entry.transfer && (
            <span className="badge">
              {entry.transferCertain ? 'Umbuchung auf ein eigenes Konto' : 'Umbuchung erkannt'}
            </span>
          )}
          {entry.transfer && !entry.transferCertain && entry.transferPeer && entry.transferPeer.line !== null && (
            <button
              type="button"
              className="link-button import-peer"
              onClick={() => onJumpToPeer(entry.transferPeer?.line as number)}
            >
              Gegenbuchung: {peerText(entry.transferPeer)}
            </button>
          )}
          {entry.transfer && !entry.transferCertain && entry.transferPeer && entry.transferPeer.line === null && (
            <span className="hint">Gegenbuchung: {peerText(entry.transferPeer)}</span>
          )}
          {entry.transferPeerId !== null && (choice.category === TRANSFER || choice.category === SAVING) && (
            <span className="badge">Gegenbuchung wird ebenfalls zur Umbuchung</span>
          )}
          {/* Decision 105: whether the row ticks its term off is chosen per item in the step before */}
          {countsTwice(entry, choice) && entry.replaces && (
            <span className="warning">
              Zählt doppelt: Der automatische Eintrag „{entry.replaces.description}“ vom {formatDate(entry.replaces.date)}{' '}
              bleibt.
            </span>
          )}
          {entry.replaces && choice.replace !== false && choice.category !== TRANSFER && (
            <span className="hint import-ticks">
              {entry.replaces.autoEntryId
                ? `Ersetzt den automatischen Eintrag „${entry.replaces.description}“ vom ${formatDate(entry.replaces.date)}`
                : `Hakt „${entry.replaces.description}“ ab (Termin ${formatDate(entry.replaces.date)})`}
            </span>
          )}
        </span>
        {asksDuplicate && entry.duplicateOf && (
          <span className="import-duplicate" role="group" aria-label={`Doppelt? ${description}`}>
            <span>
              Schon von Hand gebucht? „{entry.duplicateOf.description}“ vom {formatDate(entry.duplicateOf.date)}
            </span>
            <span className="import-duplicate-buttons">
              <button type="button" onClick={() => onChange({ ...choice, selected: false, decided: true })}>
                Ja, nicht übernehmen
              </button>
              <button type="button" onClick={() => onChange({ ...choice, selected: true, decided: true })}>
                Nein, beide behalten
              </button>
            </span>
          </span>
        )}
        <RowDetails entry={entry} />
      </span>
      <span className={entry.amount !== null && entry.amount > 0 ? 'import-amount positive' : 'import-amount'}>
        {entry.amount !== null && formatSigned(entry.amount)}
      </span>
      {/* Section 27 (38e): the kind in a column of its own; a transfer has the tick Zählt als Sparen instead of a category */}
      <span className="import-kind">
        <select
          aria-label={`Art: ${description}`}
          value={transfer ? 'transfer' : 'booking'}
          disabled={!choice.selected}
          onChange={(e) =>
            onChange({
              ...choice,
              category:
                e.target.value === 'transfer'
                  ? suggested?.value === SAVING || suggested?.value === TRANSFER
                    ? suggested.value
                    : TRANSFER
                  : '',
            })
          }
        >
          <option value="booking">{entry.amount !== null && entry.amount > 0 ? 'Einnahme' : 'Ausgabe'}</option>
          <option value="transfer">Umbuchung</option>
        </select>
      </span>
      <span className="import-category">
        {transfer ? (
          <>
          <label className="check-field">
            <input
              type="checkbox"
              aria-label={`Zählt als Sparen: ${description}`}
              checked={choice.category === SAVING}
              disabled={!choice.selected}
              onChange={(e) => onChange({ ...choice, category: e.target.checked ? SAVING : TRANSFER })}
            />
            Zählt als Sparen
          </label>
          {/* E40: Sparen or Entsparen, only with the tick; preselected by the preview (R49) */}
          {choice.category === SAVING && (
            <select
              aria-label={`Richtung: ${description}`}
              value={(choice.withdrawal ?? entry.withdrawal ?? false) ? 'out' : 'in'}
              disabled={!choice.selected}
              onChange={(e) => onChange({ ...choice, withdrawal: e.target.value === 'out' })}
            >
              <option value="in">Sparen</option>
              <option value="out">Entsparen</option>
            </select>
          )}
          </>
        ) : !withCategories ? null : (
          <CategoryPicker
            ariaLabel={`Kategorie für ${description}`}
            subAriaLabel={`Unterkategorie für ${description}`}
            value={choice.category}
            disabled={!choice.selected}
            invalid={open}
            onChange={(value) => onChange({ ...choice, category: value })}
            categories={categories}
            placeholder="Kategorie wählen …"
            createLabel={`Neue Kategorie für ${description}`}
          />
        )}
        {offered && (
          <button type="button" className="chip" onClick={() => onChange({ ...choice, category: offered.value })}>
            {offered.icon && <CategoryIcon icon={offered.icon} size={14} />}
            Vorschlag: {offered.name}
          </button>
        )}
      </span>
      {/* Ticket #160: a switch at the end of the row, so it is not mixed up with the selection on the left */}
      <label className="import-toggle">
        <input
          type="checkbox"
          className="switch"
          aria-label={`${description} importieren`}
          checked={choice.selected}
          onChange={(e) => onChange({ ...choice, selected: e.target.checked, decided: true })}
        />
        <span className="import-toggle-text">
          <span className="import-toggle-label">Importieren</span>
          <span className="import-toggle-state">{choice.selected ? 'wird übernommen' : 'wird nicht übernommen'}</span>
        </span>
      </label>
      {sameOffer && (
        <span className="import-same" role="group" aria-label={`Gleiche Buchungen wie ${description}`}>
          <span>
            Auch für {sameOffer.count === 1 ? '1 weitere Buchung' : `${sameOffer.count} weitere Buchungen`} mit „
            {description}“{entry.details?.counterpartyIban ? ' und gleicher IBAN' : ''} übernehmen?
          </span>
          <button type="button" className="primary" onClick={sameOffer.onApply}>
            Übernehmen
          </button>
          <button type="button" onClick={sameOffer.onDismiss}>
            Nein
          </button>
        </span>
      )}
    </li>
  )
}

/**
 * Issue #119: what else the bank says about a row, folded away so the list stays short; a field the bank does not
 * deliver is left out, a row without any has no details.
 */
function RowDetails({ entry }: { entry: ImportEntry }) {
  const [open, setOpen] = useState(false)
  const id = useId()
  const details = entry.details
  const fields: [string, string][] = []
  if (entry.counterparty) {
    fields.push(['Gegenseite', entry.counterparty])
  }
  if (details?.counterpartyIban) {
    fields.push(['IBAN', formatIban(details.counterpartyIban)])
  }
  if (details?.purpose) {
    fields.push(['Verwendungszweck', details.purpose])
  }
  if (details?.kind) {
    fields.push(['Art', details.kind])
  }
  if (details?.valueDate) {
    fields.push(['Wertstellung', formatDate(details.valueDate)])
  }
  if (details?.mandateId) {
    fields.push(['Mandatsreferenz', details.mandateId])
  }
  if (details?.creditorId) {
    fields.push(['Gläubiger-ID', details.creditorId])
  }
  if (details?.charges) {
    fields.push(['Entgelt', formatEuro(details.charges)])
  }
  if (fields.length === 0) {
    return null
  }
  return (
    <span className="import-details">
      <button
        type="button"
        className="link-button import-details-toggle"
        aria-expanded={open}
        aria-controls={id}
        aria-label={`Details zu ${entry.description ?? 'Buchung'}`}
        onClick={() => setOpen((v) => !v)}
      >
        {open ? 'Details ausblenden' : 'Details'}
      </button>
      {open && (
        <dl id={id}>
          {fields.map(([term, value]) => (
            <div key={term} className="import-details-field">
              <dt>{term}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>
      )}
    </span>
  )
}
