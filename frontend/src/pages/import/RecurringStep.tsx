import { useState } from 'react'
import type { ImportSeries } from '../../api/imports'
import type { Category } from '../../api/types'
import { CategoryIcon } from '../../components/ui/CategoryIcon'
import { CategoryPicker } from '../../components/CategoryPicker'
import { Icon } from '../../components/ui/Icon'
import { ProgressBar } from '../../components/ui/ProgressBar'
import { formatDate, formatSigned } from '../../format'
import { bookings, SAVING, type PlannedPost } from './importRows'

/** The group of the planning page a post or series belongs to (issue #119), by its sign; Sparen for saving. */
function groupOf(amount: number, saving: boolean): string {
  return saving ? 'Sparen' : amount > 0 ? 'Einkommen' : 'Fixkosten'
}

/**
 * Decisions 105 and 106: the step Regelmäßige Buchungen. First the items of the planning whose terms rows of the file
 * fulfil (all ticked at the start), then the new monthly series of the file (R31).
 */
export function RecurringStep({
  posts,
  isTicked,
  onTick,
  categories,
  series,
  plannedSeries,
  declinedSeries,
  onPlan,
  onReset,
  onDecline,
  withSeries,
  stageOne,
  markOpen,
}: {
  posts: PlannedPost[]
  isTicked: (post: PlannedPost) => boolean
  onTick: (posts: PlannedPost[], ticked: boolean) => void
  categories: Category[]
  series: ImportSeries[]
  /** The category (or SAVING) of each series the user saves, by its lines. */
  plannedSeries: Record<string, string>
  declinedSeries: string[]
  onPlan: (series: ImportSeries, value: string) => void
  onReset: (series: ImportSeries) => void
  onDecline: (series: ImportSeries) => void
  /** Decision 106: in stage 1 during the setup the cards are left out, the setup shows the same suggestions. */
  withSeries: boolean
  stageOne: boolean
  /** Decision 111: the user tried to go on with undecided series; their cards are marked. */
  markOpen: boolean
}) {
  const [open, setOpen] = useState(false)
  const ticked = posts.filter(isTicked)
  const rows = posts.reduce((sum, post) => sum + post.entries.length, 0)
  const tickedRows = ticked.reduce((sum, post) => sum + post.entries.length, 0)
  const shownSeries = withSeries ? series : []

  return (
    <>
      {posts.length > 0 && (
        <section className="card import-plan" aria-labelledby="import-plan-title">
          <div className="import-plan-head">
            {/* The heading holds the button, so the button has the heading as its name */}
            <div className="import-plan-title">
              <h2 id="import-plan-title">
                <button
                  type="button"
                  className="import-plan-toggle"
                  aria-expanded={open}
                  aria-controls="import-plan-list"
                  onClick={() => setOpen((v) => !v)}
                >
                  <span className="import-plan-chevron" aria-hidden="true">
                    <Icon name={open ? 'chevron-up' : 'chevron-down'} size={16} />
                  </span>
                  Schon in deiner Planung
                </button>
              </h2>
              <span className="hint">
                {bookings(rows)} zu {posts.length === 1 ? '1 Posten' : `${posts.length} Posten`} ·{' '}
                <strong>
                  {ticked.length} von {posts.length}
                </strong>{' '}
                {ticked.length === 1 ? 'wird' : 'werden'} abgehakt
              </span>
            </div>
            <span className="import-plan-actions">
              <button type="button" disabled={ticked.length === posts.length} onClick={() => onTick(posts, true)}>
                Alle abhaken
              </button>
              <button type="button" disabled={ticked.length === 0} onClick={() => onTick(posts, false)}>
                Keine
              </button>
            </span>
          </div>
          <ProgressBar value={rows === 0 ? 0 : tickedRows / rows} />
          <p className="hint">
            Diese Buchungen passen zu Posten aus deiner Planung. Die App hakt die Termine damit als bezahlt ab.
            {!open && ' Aufklappen, um einzelne Posten abzuwählen.'}
          </p>
          {open && (
            <ul className="import-plan-list" id="import-plan-list">
              {posts.map((post) => {
                const saving = post.categoryId === null
                // The amount of the item has no sign; the row has it
                const amount = post.entries[0].amount ?? 0
                const category = categories.find((c) => c.id === post.categoryId)
                return (
                  <li key={post.recurringId}>
                    <label className="import-plan-item">
                      <input
                        type="checkbox"
                        checked={isTicked(post)}
                        onChange={(e) => onTick([post], e.target.checked)}
                        aria-label={`„${post.description}“ abhaken`}
                      />
                      <span className="import-plan-main">
                        <strong>{post.description}</strong>
                        <span className="hint">
                          {' '}
                          · {groupOf(amount, saving)}
                          {category && ` · ${category.path}`}
                        </span>
                        <span className="hint import-plan-dates">
                          {bookings(post.entries.length)}:{' '}
                          {post.entries.map((entry) => entry.date && formatDate(entry.date)).join(', ')}
                        </span>
                        {!isTicked(post) && post.entries.some((entry) => entry.replaces?.autoEntryId != null) && (
                          <span className="warning import-plan-dates">
                            Zählt doppelt: Der automatische Eintrag bleibt.
                          </span>
                        )}
                        {!saving && !category && (
                          <span className="hint">
                            Die Kategorie des Postens ist archiviert; wähle sie im nächsten Schritt je Buchung.
                          </span>
                        )}
                      </span>
                      <span className={amount > 0 ? 'import-plan-amount positive' : 'import-plan-amount'}>
                        {formatSigned(amount)}
                      </span>
                    </label>
                  </li>
                )
              })}
            </ul>
          )}
        </section>
      )}

      {shownSeries.length > 0 && (
        <section className="card import-new-series" aria-labelledby="import-series-title">
          <div>
            <h2 id="import-series-title">Neue regelmäßige Buchungen</h2>
            <p className="hint">
              {stageOne
                ? 'Diese Buchungen kommen jeden Monat. Gespeichert stehen sie in deiner Planung. In Stufe 1: Nur Plan wird keine Buchung gespeichert.'
                : 'Diese Buchungen kommen jeden Monat. Gespeichert stehen sie in deiner Planung, und die App hakt ihre Termine mit diesen Buchungen ab.'}
            </p>
          </div>
          {shownSeries.map((s) => (
            <SeriesCard
              key={s.lines.join()}
              series={s}
              categories={categories}
              planned={plannedSeries[s.lines.join()] ?? null}
              declined={declinedSeries.includes(s.lines.join())}
              onPlan={(value) => onPlan(s, value)}
              onReset={() => onReset(s)}
              onDecline={() => onDecline(s)}
              stageOne={stageOne}
              markOpen={markOpen}
            />
          ))}
        </section>
      )}

      {posts.length === 0 && shownSeries.length === 0 && (
        <section className="card">
          <p className="hint">In dieser Datei gibt es keine regelmäßigen Buchungen. Weiter zum nächsten Schritt.</p>
        </section>
      )}
    </>
  )
}

/**
 * R31, decision 106: a card for rows that look like a monthly series. The category is only a suggestion; "Als Fixkosten
 * speichern" (an income: "Als Einkommen speichern") or "Als Sparrate speichern" only notes the item, it is created with
 * the import. A series of saving transfers can only be a saving rate (decision 67).
 */
function SeriesCard({
  series,
  categories,
  planned,
  declined,
  onPlan,
  onReset,
  onDecline,
  stageOne,
  markOpen,
}: {
  series: ImportSeries
  categories: Category[]
  planned: string | null
  declined: boolean
  onPlan: (value: string) => void
  onReset: () => void
  onDecline: () => void
  stageOne: boolean
  markOpen: boolean
}) {
  const [categoryId, setCategoryId] = useState('')
  const needs = markOpen && planned === null && !declined
  const suggested = categories.find((c) => c.id === series.categoryId)
  const income = series.amount > 0
  const saving = series.saving === true
  const group = groupOf(series.amount, saving)
  const label = `${group} „${series.description}“`
  const plannedName =
    planned === SAVING ? null : (categories.find((c) => String(c.id) === planned)?.path ?? null)

  return (
    <div
      className={planned !== null || declined ? 'import-series decided' : needs ? 'import-series needs' : 'import-series'}
      aria-label={label}
      role="group"
    >
      {needs && <p className="import-series-needs">Bitte entscheiden: speichern oder „Nein“</p>}
      <div className="import-series-top">
        <span>
          <strong>{series.description}</strong>
          <span className="hint"> · monatlich ab {formatDate(series.startDate)}</span>
        </span>
        <span className={income ? 'import-series-amount positive' : 'import-series-amount'}>
          {formatSigned(series.amount)} im Monat
        </span>
      </div>
      <p className="hint">
        {bookings(series.lines.length)} in der Datei
        {series.lowest !== series.highest &&
          `, schwankt zwischen ${formatSigned(series.lowest)} und ${formatSigned(series.highest)}`}
        .
      </p>
      {planned !== null ? (
        <div className="import-series-actions">
          <span className="import-series-state">
            <Icon name="check" size={16} />
            {planned === SAVING
              ? 'Wird als Sparrate gespeichert'
              : `Wird als ${income ? 'Einkommen' : 'Fixkosten'} gespeichert${plannedName ? ` · ${plannedName}` : ''}`}
          </span>
          <button type="button" className="link-button" onClick={onReset}>
            ändern
          </button>
        </div>
      ) : declined ? (
        <div className="import-series-actions">
          <span className="import-series-state muted">
            Wird nicht gespeichert.{stageOne ? '' : ' Die Buchungen bleiben variabel.'}
          </span>
          <button type="button" className="link-button" onClick={onReset}>
            ändern
          </button>
        </div>
      ) : saving ? (
        <div className="import-series-actions">
          <button type="button" className="primary" onClick={() => onPlan(SAVING)}>
            Als Sparrate speichern
          </button>
          <button type="button" onClick={onDecline}>
            Nein
          </button>
        </div>
      ) : (
        <div className="import-series-actions">
          <CategoryPicker
            ariaLabel={`Kategorie für ${label}`}
            subAriaLabel={`Unterkategorie für ${label}`}
            value={categoryId}
            onChange={setCategoryId}
            categories={categories}
            placeholder="Kategorie wählen …"
            createLabel={`Neue Kategorie für ${label}`}
          />
          {suggested && categoryId === '' && (
            <button type="button" className="chip" onClick={() => setCategoryId(String(suggested.id))}>
              <CategoryIcon icon={suggested.icon} size={14} />
              Vorschlag: {suggested.path}
            </button>
          )}
          <button type="button" className="primary" disabled={categoryId === ''} onClick={() => onPlan(categoryId)}>
            Als {income ? 'Einkommen' : 'Fixkosten'} speichern
          </button>
          {!income && (
            <button type="button" onClick={() => onPlan(SAVING)}>
              Als Sparrate speichern
            </button>
          )}
          <button type="button" onClick={onDecline}>
            Nein
          </button>
        </div>
      )}
    </div>
  )
}
