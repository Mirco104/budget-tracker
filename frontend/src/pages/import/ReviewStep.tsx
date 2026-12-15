import { useEffect, useState, type Dispatch, type SetStateAction } from 'react'
import type { ImportEntry, ImportPreview } from '../../api/imports'
import type { Category } from '../../api/types'
import { MultiFilter } from '../../components/ui/MultiFilter'
import { Segmented } from '../../components/ui/Segmented'
import { SelectionBar } from '../../components/SelectionBar'
import { categoryFits, DIRECTIONS, IMPORT_KINDS } from '../../filters'
import { formatDate, formatSigned } from '../../format'
import { useShowsCategories } from '../../useShowsCategories'
import { ImportRow } from './ImportRow'
import { KIND_OPTIONS } from './kindOptions'
import {
  bookings,
  directionOf,
  importable,
  SAVING,
  sameRowKey,
  skippedGroups,
  suggestionOf,
  TRANSFER,
  WITHOUT_CATEGORY,
  type Choice,
  type SameOffer,
} from './importRows'

/** Decision 107: the filters of the step, several values each; an empty list does not filter. */
interface ReviewFilters {
  query: string
  category: string[]
  kind: string[]
  direction: string[]
  account: string[]
  imported: string[]
}

type Field = Exclude<keyof ReviewFilters, 'query'>

const NO_FILTERS: ReviewFilters = { query: '', category: [], kind: [], direction: [], account: [], imported: [] }

/** Decision 74: the options of the filter Importieren. */
const IMPORT_STATES = [
  { value: 'YES', label: 'Wird übernommen' },
  { value: 'NO', label: 'Wird nicht übernommen' },
]

type View = 'all' | 'skipped'

/**
 * Decision 107: the step Buchungen prüfen. The rows as before (switch, category, suggestion, selection, offer for the
 * same rows), filters with several values each, a line with the open rows as quick filters, and the rows that are not
 * imported, one group per reason (decision 108).
 */
export function ReviewStep({
  preview,
  categories,
  choices,
  setChoices,
  chosenByKey,
  setChosenByKey,
  isRecurring,
}: {
  preview: ImportPreview
  categories: Category[]
  choices: Record<string, Choice>
  setChoices: Dispatch<SetStateAction<Record<string, Choice>>>
  chosenByKey: Record<string, string>
  setChosenByKey: Dispatch<SetStateAction<Record<string, string>>>
  /** Fix (P5): the row ticks a term off or belongs to a series that is saved. */
  isRecurring: (entry: ImportEntry) => boolean
}) {
  const withCategories = useShowsCategories()
  const [view, setView] = useState<View>('all')
  const [filters, setFilters] = useState<ReviewFilters>(NO_FILTERS)
  const [pinned, setPinned] = useState<string[]>([])
  const [selecting, setSelecting] = useState(false)
  const [chosenRows, setChosenRows] = useState<string[]>([])
  const [assignCategory, setAssignCategory] = useState('')
  const [notice, setNotice] = useState<string | null>(null)
  const [highlighted, setHighlighted] = useState<number | null>(null)
  const [sameOffer, setSameOffer] = useState<SameOffer | null>(null)

  const rows = preview.entries.filter((entry) => importable(entry) && entry.fingerprint !== null)
  const groups = skippedGroups(preview.entries)
  const notImported = groups.reduce((sum, group) => sum + group.entries.length, 0)
  const choiceOf = (entry: ImportEntry) => choices[entry.fingerprint as string]
  const selected = rows.filter((entry) => choiceOf(entry).selected)
  const open = selected.filter((entry) => choiceOf(entry).category === '')
  const suggestionFor = (entry: ImportEntry) => suggestionOf(entry, categories, chosenByKey)
  // An uncertain transfer (R27) is only set by its own button, never by the bulk button (code review, 08.11.2026)
  // Decision 112: below stage 4 only a recognized Umbuchung or Sparen is a suggestion
  const withSuggestion = open.filter((entry) => {
    const suggestion = suggestionFor(entry)
    return (
      suggestion !== null &&
      (withCategories || suggestion.value === TRANSFER || suggestion.value === SAVING) &&
      !(entry.transfer && !entry.transferCertain)
    )
  })

  // The value of a row per filter field
  function valueOf(entry: ImportEntry, field: Field): string {
    const choice = choiceOf(entry)
    switch (field) {
      case 'category':
        return choice.selected && choice.category === '' ? WITHOUT_CATEGORY : choice.category
      case 'kind':
        return isRecurring(entry) ? 'RECURRING' : 'SINGLE'
      case 'direction':
        return directionOf(entry)
      case 'account':
        return entry.source ?? ''
      case 'imported':
        return choice.selected ? 'YES' : 'NO'
    }
  }

  function matches(entry: ImportEntry, current: ReviewFilters, except?: Field): boolean {
    const search = current.query.trim().toLocaleLowerCase('de-DE')
    if (search !== '' && !(entry.description ?? '').toLocaleLowerCase('de-DE').includes(search)) {
      return false
    }
    return (['category', 'kind', 'direction', 'account', 'imported'] as Field[]).every((field) => {
      const wanted = current[field]
      if (field === except || wanted.length === 0) {
        return true
      }
      const value = valueOf(entry, field)
      // R32: a parent category also fits the rows of its subcategories
      return field === 'category'
        ? wanted.some((w) => categoryFits(value, w, categories))
        : wanted.includes(value)
    })
  }

  // Ticket #84: the hits of each value of a field with the other filters
  function countsOf(field: Field, values: string[]): Map<string, number> {
    const result = new Map<string, number>()
    for (const entry of rows) {
      if (!matches(entry, filters, field)) {
        continue
      }
      for (const value of values) {
        const hit =
          field === 'category' ? categoryFits(valueOf(entry, field), value, categories) : valueOf(entry, field) === value
        if (hit) {
          result.set(value, (result.get(value) ?? 0) + 1)
        }
      }
    }
    return result
  }

  const filterActive = filters.query.trim() !== '' || (Object.keys(NO_FILTERS) as (keyof ReviewFilters)[]).some(
    (key) => key !== 'query' && filters[key].length > 0,
  )
  const outsideFilter = (entry: ImportEntry) => !matches(entry, filters)
  const listed = rows.filter((entry) => !outsideFilter(entry) || pinned.includes(entry.fingerprint as string))
  // Decision 74: the shown rows that no longer fit the filters, until "Filter aktualisieren"
  const stale = listed.filter(outsideFilter).length
  // The chosen rows the filters hide; they are taken over all the same
  const hiddenSelected = selected.filter((entry) => !listed.includes(entry)).length
  // Ticket #136: the shown rows that are imported can be chosen; only the shown chosen ones get the category
  const choosable = listed.filter((entry) => choiceOf(entry).selected)
  const chosenShown = choosable.filter((entry) => chosenRows.includes(entry.fingerprint as string))

  const categoryOptions = withCategories
    ? [
        { value: WITHOUT_CATEGORY, label: 'Ohne Kategorie' },
        { value: TRANSFER, label: 'Umbuchung' },
        { value: SAVING, label: 'Sparen' },
        ...categories
          .filter((c) => c.parentId === null)
          .flatMap((parent) => [
            { value: String(parent.id), label: parent.name },
            ...categories
              .filter((c) => c.parentId === parent.id)
              .map((child) => ({ value: String(child.id), label: child.name, indent: true })),
          ]),
      ]
    : [
        { value: WITHOUT_CATEGORY, label: 'Einnahme oder Ausgabe' },
        { value: TRANSFER, label: 'Umbuchung' },
        { value: SAVING, label: 'Sparen' },
      ]
  const accountOptions = preview.sources.map((source) => ({ value: source.key, label: source.name }))

  function changeFilters(next: ReviewFilters) {
    setFilters(next)
    setPinned([])
  }

  function setField(field: Field, value: string[]) {
    changeFilters({ ...filters, [field]: value })
  }

  function pin(entry: ImportEntry) {
    const fingerprint = entry.fingerprint as string
    setPinned((current) => (current.includes(fingerprint) ? current : [...current, fingerprint]))
  }

  // R27: the hint of a transfer jumps to its counterpart in the same file; a hidden counterpart is pinned
  function jumpToPeer(line: number) {
    setView('all')
    const peer = rows.find((entry) => entry.line === line)
    if (peer && outsideFilter(peer)) {
      pin(peer)
    }
    setHighlighted(line)
  }

  useEffect(() => {
    if (highlighted === null) {
      return
    }
    document.getElementById(`import-line-${highlighted}`)?.scrollIntoView?.({ block: 'center' })
    const timer = window.setTimeout(() => setHighlighted(null), 2000)
    return () => window.clearTimeout(timer)
  }, [highlighted])

  function toggleChosen(entry: ImportEntry) {
    const key = entry.fingerprint as string
    setChosenRows((current) => (current.includes(key) ? current.filter((k) => k !== key) : [...current, key]))
  }

  function stopSelecting() {
    setSelecting(false)
    setChosenRows([])
    setAssignCategory('')
  }

  const categoryName = (value: string) =>
    value === TRANSFER
      ? 'Umbuchung'
      : value === SAVING
        ? 'Sparen'
        : (categories.find((c) => String(c.id) === value)?.path ?? '')

  // US33: a category chosen for a row becomes the suggestion of the open rows with the same key (R29); a transfer does not
  function change(entry: ImportEntry, next: Choice) {
    const before = choiceOf(entry)
    setChoices((current) => ({ ...current, [entry.fingerprint as string]: next }))
    // The row stays in sight while it is edited, even when it no longer passes the filters
    pin(entry)
    const chose = next.category !== '' && next.category !== before.category
    if (chose && next.category !== TRANSFER && next.category !== SAVING && entry.suggestionKey) {
      setChosenByKey((current) => ({ ...current, [entry.suggestionKey as string]: next.category }))
    }
    // Ticket #162: a category (no transfer or saving) chosen in a row is offered to the open rows of the same kind
    const key = sameRowKey(entry)
    const same =
      chose && next.category !== TRANSFER && next.category !== SAVING
        ? open.filter((other) => other !== entry && sameRowKey(other) === key)
        : []
    setSameOffer(
      same.length > 0
        ? { line: entry.line, category: next.category, fingerprints: same.map((other) => other.fingerprint as string) }
        : null,
    )
  }

  // Ticket #162: the rows of the offer that are still open get its category
  function applySameOffer(offer: SameOffer) {
    const targets = offer.fingerprints.filter((fingerprint) => {
      const choice = choices[fingerprint]
      return choice?.selected && choice.category === ''
    })
    setChoices((current) => {
      const updated = { ...current }
      for (const fingerprint of targets) {
        updated[fingerprint] = { ...updated[fingerprint], category: offer.category }
      }
      return updated
    })
    setNotice(
      `${targets.length === 1 ? '1 weitere Buchung' : `${targets.length} weitere Buchungen`} „${categoryName(offer.category)}“ zugeordnet.`,
    )
    setSameOffer(null)
  }

  // Ticket #136: the chosen rows get one category at once, also an uncertain transfer, as the user chose it
  function assignChosen() {
    const targets = chosenShown
    setChoices((current) => {
      const updated = { ...current }
      for (const entry of targets) {
        updated[entry.fingerprint as string] = { ...updated[entry.fingerprint as string], category: assignCategory }
      }
      return updated
    })
    if (assignCategory !== TRANSFER && assignCategory !== SAVING) {
      setChosenByKey((current) => {
        const updated = { ...current }
        for (const entry of targets) {
          if (entry.suggestionKey) {
            updated[entry.suggestionKey] = assignCategory
          }
        }
        return updated
      })
    }
    setNotice(`${bookings(targets.length)} „${categoryName(assignCategory)}“ zugeordnet.`)
    setAssignCategory('')
    setChosenRows([])
  }

  // Decision 46: one click takes over the shown suggestion of every open row
  function acceptSuggestions() {
    setChoices((current) => {
      const updated = { ...current }
      for (const entry of withSuggestion) {
        const suggestion = suggestionFor(entry)
        if (suggestion) {
          updated[entry.fingerprint as string] = { ...updated[entry.fingerprint as string], category: suggestion.value }
        }
      }
      return updated
    })
  }

  const unselected = rows.length - selected.length

  return (
    <section className="card import-review" aria-label="Buchungen prüfen">
      <div className="import-toolbar">
        <Segmented
          label="Buchungen"
          className="import-view"
          value={view}
          onChange={setView}
          options={[
            { value: 'all', label: `Neu (${rows.length})` },
            { value: 'skipped', label: `Nicht importiert (${notImported})` },
          ]}
        />
        {view === 'all' && (
          <button type="button" disabled={withSuggestion.length === 0} onClick={acceptSuggestions}>
            Alle Vorschläge übernehmen ({withSuggestion.length})
          </button>
        )}
      </div>

      {view === 'skipped' && (
        <div className="import-skipped">
          {groups.length === 0 && <p className="hint">Alle Buchungen der Datei sind neu.</p>}
          {groups.map((group) => (
            <details key={group.key} className="import-skipped-group">
              <summary>
                <strong>
                  {bookings(group.entries.length)} {group.entries.length === 1 ? 'ist' : 'sind'} {group.label}
                </strong>
                <span className="hint"> {group.sentence}</span>
              </summary>
              <ul className="import-list skipped" aria-label={`${group.label}`}>
                {group.entries.map((entry) => (
                  <li key={entry.line} className="import-row unselected">
                    <span className="import-date">{entry.date ? formatDate(entry.date) : `Zeile ${entry.line}`}</span>
                    <span className="import-main">
                      <span className="import-description">{entry.description ?? '–'}</span>
                    </span>
                    <span className="import-amount">{entry.amount !== null && formatSigned(entry.amount)}</span>
                  </li>
                ))}
              </ul>
            </details>
          ))}
        </div>
      )}

      {view === 'all' && rows.length === 0 && <p className="hint">In dieser Datei gibt es keine neuen Buchungen.</p>}

      {view === 'all' && rows.length > 0 && (
        <>
          <p className="import-status">
            {withCategories &&
              (open.length > 0 ? (
                <button
                  type="button"
                  className="link-button import-status-open"
                  onClick={() => changeFilters({ ...NO_FILTERS, category: [WITHOUT_CATEGORY] })}
                >
                  {open.length} ohne Kategorie
                </button>
              ) : (
                <span className="import-status-done">Alle mit Kategorie</span>
              ))}
            <button type="button" className="link-button" onClick={() => changeFilters({ ...NO_FILTERS, imported: ['YES'] })}>
              {selected.length} {selected.length === 1 ? 'wird' : 'werden'} übernommen
            </button>
            <button type="button" className="link-button" onClick={() => changeFilters({ ...NO_FILTERS, imported: ['NO'] })}>
              {unselected} {unselected === 1 ? 'wird' : 'werden'} nicht übernommen
            </button>
          </p>

          <div className="filter-row import-filters">
            <label className="search">
              <input
                type="search"
                aria-label="Beschreibung suchen"
                placeholder="Beschreibung suchen"
                value={filters.query}
                onChange={(e) => changeFilters({ ...filters, query: e.target.value })}
              />
            </label>
            <MultiFilter
              label={withCategories ? 'Kategorie' : 'Zählt als'}
              allLabel={withCategories ? 'Alle Kategorien' : 'Alle Arten'}
              options={categoryOptions}
              counts={countsOf('category', categoryOptions.map((option) => option.value))}
              value={filters.category}
              onChange={(value) => setField('category', value)}
            />
            {/* Decision 110: stage 3 filters only by search, Zählt als and Übernehmen */}
            {withCategories && (
              <>
                <MultiFilter
                  label="Fix oder variabel"
                  allLabel="Fix und variabel"
                  options={IMPORT_KINDS}
                  counts={countsOf('kind', IMPORT_KINDS.map((option) => option.value))}
                  value={filters.kind}
                  onChange={(value) => setField('kind', value)}
                />
                <MultiFilter
                  label="Einnahmen oder Ausgaben"
                  allLabel="Einnahmen und Ausgaben"
                  options={DIRECTIONS}
                  counts={countsOf('direction', DIRECTIONS.map((option) => option.value))}
                  value={filters.direction}
                  onChange={(value) => setField('direction', value)}
                />
                {accountOptions.length > 1 && (
                  <MultiFilter
                    label="Konto"
                    allLabel="Alle Konten"
                    options={accountOptions}
                    counts={countsOf('account', accountOptions.map((option) => option.value))}
                    value={filters.account}
                    onChange={(value) => setField('account', value)}
                  />
                )}
              </>
            )}
            <MultiFilter
              label="Übernehmen"
              allLabel="Übernehmen: alle"
              options={IMPORT_STATES}
              counts={countsOf('imported', IMPORT_STATES.map((option) => option.value))}
              value={filters.imported}
              onChange={(value) => setField('imported', value)}
            />
            <button
              type="button"
              className="chip plain import-select-toggle"
              aria-pressed={selecting}
              onClick={() => (selecting ? stopSelecting() : setSelecting(true))}
            >
              Auswählen
            </button>
          </div>
          {filterActive && (
            <p className="hint import-filter-summary">
              {listed.length} von {bookings(rows.length)}
              {/* Decision 74: an edited row stays in sight although it no longer fits; this applies the filters again */}
              {stale > 0 && (
                <>
                  {' · '}
                  {stale === 1 ? '1 passt nicht mehr zum Filter' : `${stale} passen nicht mehr zum Filter`}
                  <button type="button" className="link-button" onClick={() => setPinned([])}>
                    Filter aktualisieren
                  </button>
                </>
              )}
              <button type="button" className="link-button" onClick={() => changeFilters(NO_FILTERS)}>
                Filter zurücksetzen
              </button>
            </p>
          )}

          {notice && (
            <p className="success" role="status">
              {notice}
            </p>
          )}

          {/* Ticket #160: the bar sits above the list and stays at the top while the list scrolls */}
          {selecting && (
            <SelectionBar
              count={chosenShown.length}
              shown={choosable.length}
              onSelectAll={() => setChosenRows(choosable.map((entry) => entry.fingerprint as string))}
              onClear={() => setChosenRows([])}
              categories={categories}
              value={assignCategory}
              onChange={setAssignCategory}
              leading={KIND_OPTIONS}
              onAssign={assignChosen}
              onDone={stopSelecting}
            />
          )}

          {listed.length > 0 && (
            // Ticket #160: the column heads of the table; the rows below use the same columns
            <div className={`import-row import-head${selecting ? ' selecting' : ''}`} aria-hidden="true">
              {selecting && <span className="import-pick" />}
              <span className="import-date">Datum</span>
              <span className="import-main">Beschreibung</span>
              <span className="import-amount">Betrag</span>
              <span className="import-kind">Art</span>
              <span className="import-category">{withCategories ? 'Kategorie' : ''}</span>
              <span className="import-toggle">Importieren</span>
            </div>
          )}
          <ul className={`import-list${selecting ? ' selecting' : ''}`} aria-label="Neue Buchungen">
            {listed.map((entry) => (
              <ImportRow
                key={entry.fingerprint}
                entry={entry}
                choice={choiceOf(entry)}
                categories={categories}
                suggested={suggestionFor(entry)}
                highlighted={highlighted === entry.line}
                outsideFilter={outsideFilter(entry)}
                onJumpToPeer={jumpToPeer}
                onChange={(next) => change(entry, next)}
                chosen={selecting ? chosenRows.includes(entry.fingerprint as string) : undefined}
                onToggleChosen={() => toggleChosen(entry)}
                sameOffer={
                  sameOffer?.line === entry.line && choiceOf(entry).category === sameOffer.category
                    ? {
                        count: sameOffer.fingerprints.length,
                        onApply: () => applySameOffer(sameOffer),
                        onDismiss: () => setSameOffer(null),
                      }
                    : undefined
                }
              />
            ))}
            {listed.length === 0 && <li className="hint">Keine Buchungen für diesen Filter.</li>}
          </ul>
          {hiddenSelected > 0 && (
            <p className="hint import-hidden">
              {hiddenSelected === 1
                ? 'Davon ist 1 gewählte Buchung vom Filter ausgeblendet; sie wird trotzdem übernommen.'
                : `Davon sind ${hiddenSelected} gewählte Buchungen vom Filter ausgeblendet; sie werden trotzdem übernommen.`}
            </p>
          )}
        </>
      )}
    </section>
  )
}
