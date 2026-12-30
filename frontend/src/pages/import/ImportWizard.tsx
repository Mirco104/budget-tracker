import { useState } from 'react'
import { useMe } from '../../api/auth'
import { errorText } from '../../api/client'
import {
  useCommitImport,
  type ImportBatch,
  type ImportEntry,
  type ImportPreview,
  type ImportRequest,
  type ImportSeries,
  type MissingAuto,
} from '../../api/imports'
import type { BankAccount, Category } from '../../api/types'
import { ErrorMessage } from '../../components/ui/ErrorMessage'
import { Stepper } from '../../components/ui/Stepper'
import { formatDate, formatEuro, parseAmountInput } from '../../format'
import { AccountStep } from './AccountStep'
import {
  accountIds,
  bookings,
  carriedChoices,
  countsTwice,
  importable,
  initialAccounts,
  initialBalances,
  initialChoices,
  NEW_ACCOUNT,
  plannedPosts,
  replacesValue,
  SAVING,
  skippedGroups,
  suggestionOf,
  TRANSFER,
  type PlannedPost,
} from './importRows'
import { ImportRow } from './ImportRow'
import { RecurringStep } from './RecurringStep'
import { ReviewStep } from './ReviewStep'

type Step = 'account' | 'recurring' | 'review' | 'summary'

/** Decision 109: what happens with the rows without a category. */
type Rest = 'all' | 'finished'

/**
 * Decision 103: the import of a read file in steps, Konto → Regelmäßige Buchungen → Buchungen prüfen → Übernehmen (in
 * stage 1 without Buchungen prüfen). The choices live here, so going back and forth keeps them.
 */
export function ImportWizard({
  preview,
  accounts,
  categories,
  inSetup,
  onAccounts,
  onDone,
  onCancel,
}: {
  preview: ImportPreview
  accounts: BankAccount[]
  categories: Category[]
  /** US40: during the setup stage 1 leaves out the series cards and leads back to the setup (decision 106). */
  inSetup: boolean
  /** Calculates the preview again for the chosen accounts; transfers, duplicates and terms depend on them. */
  onAccounts: (accounts: Record<string, number | null>) => Promise<ImportPreview>
  onDone: (message: string, batch: ImportBatch | null, missing: MissingAuto[]) => void
  onCancel: () => void
}) {
  const stage = useMe().data?.istStage ?? 4
  const withCategories = stage === 4
  const stageOne = stage === 1
  const commit = useCommitImport()
  const activeAccounts = accounts.filter((account) => !account.archived)
  const [step, setStep] = useState<Step>('account')
  const [choices, setChoices] = useState(() => initialChoices(preview, stage, categories))
  // Decision 110: in stage 1 the balance of the file is an option and starts unticked
  const [balances, setBalances] = useState(() => (stage === 1 ? {} : initialBalances(preview)))
  // Decision 110: in stage 2 a balance per source entered by hand, when the file has none
  const [manualBalances, setManualBalances] = useState<Record<string, string>>({})
  // Decision 111: the user tried to go on with undecided series, so their cards are marked
  const [markOpen, setMarkOpen] = useState(false)
  // Decision 110: in stage 2 the rows show only on request
  const [showRows, setShowRows] = useState(false)
  const [sourceAccounts, setSourceAccounts] = useState(() => initialAccounts(preview, activeAccounts))
  // The accounts the shown preview was calculated for
  const [calculated, setCalculated] = useState(() =>
    Object.fromEntries(preview.sources.map((source) => [source.key, source.accountId])),
  )
  const [calculating, setCalculating] = useState(false)
  // Named as recognized only the account the app knew itself, not one chosen before the preview was calculated again
  const [recognized] = useState(calculated)
  // R31: the series the user saves by their lines, with their category or SAVING; and the ones he declined
  const [plannedSeries, setPlannedSeries] = useState<Record<string, string>>({})
  const [declinedSeries, setDeclinedSeries] = useState<string[]>([])
  // The last category the user chose per key; it is a suggestion for the other rows with that key (R29)
  const [chosenByKey, setChosenByKey] = useState<Record<string, string>>({})
  const [rest, setRest] = useState<Rest>('all')
  const [error, setError] = useState<string | null>(null)

  // Decision 106: in stage 1 during the setup the setup shows the regular bookings, so that step is left out
  const withSeries = !(stageOne && inSetup)
  // Decision 110: stage 1 and 2 have no step Buchungen prüfen; in stage 2 the first step is about the balance too
  const steps: { value: Step; label: string }[] = [
    { value: 'account', label: stage === 2 ? 'Konto & Kontostand' : 'Konto' },
    ...(withSeries ? [{ value: 'recurring' as Step, label: 'Regelmäßige Buchungen' }] : []),
    ...(stage >= 3 ? [{ value: 'review' as Step, label: 'Buchungen prüfen' }] : []),
    { value: 'summary', label: 'Übernehmen' },
  ]
  const index = steps.findIndex((s) => s.value === step)

  const rows = stageOne ? [] : preview.entries.filter((entry) => importable(entry) && entry.fingerprint !== null)
  const choiceOf = (entry: ImportEntry) => choices[entry.fingerprint as string]
  const selected = rows.filter((entry) => choiceOf(entry).selected)
  const open = withCategories ? selected.filter((entry) => choiceOf(entry).category === '') : []
  const finished = selected.filter((entry) => !open.includes(entry))
  const posts = stageOne ? [] : plannedPosts(preview.entries)
  const series = preview.series
  const savedSeries = withSeries ? series.filter((s) => plannedSeries[s.lines.join()] !== undefined) : []

  // Decision 110: the day of the last booking of each source in the file, for a balance entered by hand
  const lastDates: Record<string, string | null> = Object.fromEntries(
    preview.sources.map((source) => [
      source.key,
      preview.entries
        .filter((entry) => entry.source === source.key && entry.date !== null)
        .map((entry) => entry.date as string)
        .sort()
        .at(-1) ?? null,
    ]),
  )
  const manualText = (key: string) => (stage === 2 ? (manualBalances[key] ?? '').trim() : '')
  // Decision 92 and 110: the balance a source takes over, from the file or entered by hand; null for none
  function balanceOf(source: ImportPreview['sources'][number]): { date: string; amount: number } | null {
    if (source.balanceAmount !== null) {
      return balances[source.key] ? { date: source.balanceDate as string, amount: source.balanceAmount } : null
    }
    const amount = manualText(source.key) === '' ? null : parseAmountInput(manualText(source.key))
    const date = lastDates[source.key]
    return amount !== null && date ? { date, amount } : null
  }
  const invalidBalance = preview.sources.some(
    (source) => source.balanceAmount === null && manualText(source.key) !== '' && parseAmountInput(manualText(source.key)) === null,
  )

  const isTicked = (post: PlannedPost) => post.entries.some((entry) => choiceOf(entry).replace !== false)

  // Decision 105: ticking an item gives its rows the category of the item (Sparen for a saving item) and lets them
  // tick its term off; unticking takes both back, a category the user chose himself stays
  function tick(targets: PlannedPost[], ticked: boolean) {
    setChoices((current) => {
      const updated = { ...current }
      for (const post of targets) {
        for (const entry of post.entries) {
          const fingerprint = entry.fingerprint as string
          const choice = updated[fingerprint]
          const value = replacesValue(entry)
          const known = value === SAVING || categories.some((c) => String(c.id) === value)
          const own = known && (value === SAVING || (withCategories && !entry.transfer)) ? value : ''
          // Decision 110: in stage 2 only regular rows are taken over, so the tick also switches the row
          const selected = stage === 2 && entry.status === 'NEW' ? { selected: ticked } : {}
          updated[fingerprint] = ticked
            ? { ...choice, ...selected, replace: true, category: choice.category === '' ? own : choice.category }
            : { ...choice, ...selected, replace: false, category: choice.category === own ? '' : choice.category }
        }
      }
      return updated
    })
  }

  // R31: the value a row of a saved series gets: the category of the series in stage 4, Sparen for a saving series
  function seriesValue(value: string): string {
    return value === SAVING || withCategories ? value : ''
  }

  function planSeries(s: ImportSeries, value: string) {
    setPlannedSeries((current) => ({ ...current, [s.lines.join()]: value }))
    setDeclinedSeries((current) => current.filter((lines) => lines !== s.lines.join()))
    setChoices((current) => {
      const updated = { ...current }
      for (const entry of rows) {
        if (s.lines.includes(entry.line)) {
          updated[entry.fingerprint as string] = {
            ...updated[entry.fingerprint as string],
            category: seriesValue(value),
            // Decision 110: in stage 2 the rows of a saved series are taken over
            ...(stage === 2 && entry.status === 'NEW' ? { selected: true } : {}),
          }
        }
      }
      return updated
    })
  }

  function resetSeries(s: ImportSeries) {
    const value = plannedSeries[s.lines.join()]
    setPlannedSeries((current) => {
      const updated = { ...current }
      delete updated[s.lines.join()]
      return updated
    })
    setDeclinedSeries((current) => current.filter((lines) => lines !== s.lines.join()))
    if (value !== undefined) {
      setChoices((current) => {
        const updated = { ...current }
        for (const entry of rows) {
          const fingerprint = entry.fingerprint as string
          if (s.lines.includes(entry.line) && updated[fingerprint].category === seriesValue(value)) {
            updated[fingerprint] = { ...updated[fingerprint], category: '' }
          }
        }
        return updated
      })
    }
  }

  // P5: Fix for a row that ticks a term off or belongs to a saved series
  function isRecurring(entry: ImportEntry): boolean {
    const choice = choiceOf(entry)
    const ticks = entry.replaces !== null && choice.replace !== false && choice.category !== TRANSFER
    return ticks || savedSeries.some((s) => s.lines.includes(entry.line))
  }

  // Ticket #238: the fingerprint of the counterpart of a transfer in the same file, when it is taken over too
  const peerFingerprint = (entry: ImportEntry): string | undefined => {
    const line = entry.transferPeer?.line
    return line == null ? undefined : (preview.entries.find((other) => other.line === line)?.fingerprint ?? undefined)
  }

  function request(entries: ImportEntry[]): ImportRequest {
    // R31: a row of a saved series belongs to it unless it is a plain transfer; decision 106: a saved series is created
    // also without a row of this import
    const inSeries = (entry: ImportEntry, s: ImportSeries) =>
      s.lines.includes(entry.line) && choiceOf(entry).category !== TRANSFER
    return {
      ...(savedSeries.length > 0
        ? {
            series: savedSeries.map((s) => {
              const planned = plannedSeries[s.lines.join()]
              return {
                startDate: s.startDate,
                amount: s.amount,
                description: s.description,
                ...(planned === SAVING ? { saving: true, ...(s.targetAccountId != null ? { targetAccountId: s.targetAccountId } : {}) } : { categoryId: Number(planned) }),
                source: s.source,
              }
            }),
          }
        : {}),
      profile: preview.profile,
      sources: preview.sources.map((source) => {
        const chosen = sourceAccounts[source.key]
        // Decision 92: the balance of the file, when it is taken over; decision 110: or the one entered by hand
        const own = balanceOf(source)
        const balance = own ? { balanceDate: own.date, balanceAmount: own.amount } : {}
        return chosen === NEW_ACCOUNT
          ? { key: source.key, newAccountName: source.suggestedName, ...balance }
          : { key: source.key, accountId: Number(chosen), ...balance }
      }),
      rows: entries.map((entry) => {
        const choice = choiceOf(entry)
        const category = choice.category
        const transfer = category === TRANSFER
        // Decision 67: the kind Sparen is a transfer that counts as saving; it may fulfil a term
        const saving = category === SAVING
        const seriesIndex = savedSeries.findIndex((s) => inSeries(entry, s))
        return {
          fingerprint: entry.fingerprint as string,
          source: entry.source as string,
          date: entry.date as string,
          amount: entry.amount as number,
          description: entry.description as string,
          counterparty: entry.counterparty,
          bankCategory: entry.bankCategory,
          // R37, R40: a row without a category becomes a booking without category
          categoryId: transfer || saving || category === '' ? null : Number(category),
          transfer,
          ...(saving ? { saving, withdrawal: choice.withdrawal ?? entry.withdrawal ?? false } : {}),
          ...((transfer || saving) && entry.transferPeerId !== null ? { transferPeerId: entry.transferPeerId } : {}),
          // Ticket #238: the IBAN of the other side; a counterpart in the same file is pointed to by its fingerprint
          ...(entry.details?.counterpartyIban ? { counterpartyIban: entry.details.counterpartyIban } : {}),
          ...((transfer || saving) && peerFingerprint(entry) ? { transferPeerFingerprint: peerFingerprint(entry) } : {}),
          // Decision 105: a row of a ticked item ticks its term off; a row of a new series does not
          ...(!transfer && seriesIndex < 0 && (choice.replace ?? true) && entry.replaces
            ? { replaces: { recurringId: entry.replaces.recurringId, date: entry.replaces.date } }
            : {}),
          ...(seriesIndex >= 0 ? { series: seriesIndex } : {}),
        }
      }),
    }
  }

  const taken = rest === 'finished' ? finished : selected
  const doubled = taken.filter((entry) => countsTwice(entry, choiceOf(entry)))
  const balanceSources = preview.sources.flatMap((source) => {
    const balance = balanceOf(source)
    return balance ? [{ key: source.key, ...balance }] : []
  })
  const nothingToSave = taken.length === 0 && savedSeries.length === 0 && balanceSources.length === 0

  async function handleCommit() {
    setError(null)
    if (nothingToSave) {
      onDone('Es wurde nichts übernommen.', null, [])
      return
    }
    try {
      const result = await commit.mutateAsync(request(taken))
      const replaced = result.replacedAuto ?? 0
      const left = rest === 'finished' && open.length > 0
      const message = [
        taken.length === 0
          ? savedSeries.length > 0
            ? `${savedSeries.length === 1 ? '1 Posten' : `${savedSeries.length} Posten`} in deiner Planung gespeichert.`
            : 'Kontostand übernommen.'
          : result.created === 0
            ? 'Nichts Neues: alle gewählten Buchungen waren schon importiert.'
            : `${bookings(result.created)} übernommen${
                replaced > 0
                  ? `, ${replaced === 1 ? '1 automatischer Eintrag' : `${replaced} automatische Einträge`} durch die echte Buchung ersetzt`
                  : ''
              }.`,
        left
          ? `${bookings(open.length)} ohne Kategorie ${open.length === 1 ? 'wurde' : 'wurden'} nicht übernommen; importiere die Datei dafür später noch einmal.`
          : '',
      ]
        .filter(Boolean)
        .join(' ')
      onDone(message, result.batch, result.missingAuto ?? [])
    } catch (e) {
      setError(errorText(e, 'Übernehmen fehlgeschlagen.'))
    }
  }

  const undecided = withSeries
    ? series.filter((s) => plannedSeries[s.lines.join()] === undefined && !declinedSeries.includes(s.lines.join())).length
    : 0
  const commitLabel =
    taken.length > 0 ? `${bookings(taken.length)} übernehmen` : inSetup ? 'Für Vorschläge nutzen' : 'Übernehmen'

  function go(next: Step) {
    setStep(next)
    window.scrollTo?.({ top: 0 })
  }

  // The accounts are chosen: a preview calculated for others is calculated again first
  async function leaveAccounts() {
    const chosen = accountIds(sourceAccounts)
    if (Object.entries(chosen).some(([key, id]) => calculated[key] !== id)) {
      setError(null)
      setCalculating(true)
      try {
        const next = await onAccounts(chosen)
        setChoices((current) =>
          carriedChoices(initialChoices(preview, stage, categories), current, initialChoices(next, stage, categories)),
        )
        setCalculated(chosen)
      } catch (e) {
        setError(errorText(e, 'Die Datei konnte nicht gelesen werden.'))
        return
      } finally {
        setCalculating(false)
      }
    }
    go(steps[index + 1].value)
  }

  // Decision 111: Weiter from Regelmäßige Buchungen only once every new series is decided; else mark the open ones
  function goOn() {
    if (step === 'account') {
      void leaveAccounts()
      return
    }
    if (step === 'recurring' && undecided > 0) {
      setMarkOpen(true)
      window.setTimeout(() => document.querySelector('.import-series.needs')?.scrollIntoView?.({ block: 'center' }), 0)
      return
    }
    go(steps[index + 1].value)
  }

  // Decision 110: in stage 2 the rows that are not taken over count as variable expenses
  const restExpenses = rows.filter((entry) => !choiceOf(entry).selected && (entry.amount ?? 0) < 0).length
  const allRecurring = taken.every(isRecurring)

  return (
    <div className="import-wizard">
      <Stepper steps={steps} current={step} onSelect={go} />

      {step === 'account' && (
        <AccountStep
          preview={preview}
          accounts={activeAccounts}
          stage={stage}
          recognized={recognized}
          sourceAccounts={sourceAccounts}
          onSourceAccount={(key, value) => setSourceAccounts((current) => ({ ...current, [key]: value }))}
          balances={balances}
          onBalance={(key, checked) => setBalances((current) => ({ ...current, [key]: checked }))}
          manualBalances={manualBalances}
          onManualBalance={(key, text) => setManualBalances((current) => ({ ...current, [key]: text }))}
          lastDates={lastDates}
        />
      )}

      {step === 'recurring' && (
        <RecurringStep
          posts={posts}
          isTicked={isTicked}
          onTick={tick}
          categories={categories}
          series={series}
          plannedSeries={plannedSeries}
          declinedSeries={declinedSeries}
          onPlan={planSeries}
          onReset={resetSeries}
          onDecline={(s) => {
            resetSeries(s)
            setDeclinedSeries((current) => [...current, s.lines.join()])
            // Decision 110: in stage 2 the rows of a declined series count as variable expenses
            if (stage === 2) {
              setChoices((current) => {
                const updated = { ...current }
                for (const entry of rows) {
                  if (s.lines.includes(entry.line)) {
                    updated[entry.fingerprint as string] = { ...updated[entry.fingerprint as string], selected: false }
                  }
                }
                return updated
              })
            }
          }}
          withSeries={withSeries}
          stageOne={stageOne}
          markOpen={markOpen}
        />
      )}

      {step === 'review' && (
        <>
          {stage === 3 && (
            <p className="import-stage-note">
              In <strong>Stufe 3: Buchungen</strong> gibt es keine Kategorien. Du wählst nur, was eine Buchung ist:
              Einnahme oder Ausgabe, Umbuchung oder Sparen.
            </p>
          )}
          <ReviewStep
            preview={preview}
            categories={categories}
            choices={choices}
            setChoices={setChoices}
            chosenByKey={chosenByKey}
            setChosenByKey={setChosenByKey}
            isRecurring={isRecurring}
          />
        </>
      )}

      {step === 'summary' && (
        <section className="card import-summary" aria-labelledby="import-summary-title">
          <h2 id="import-summary-title">Das passiert, wenn du übernimmst</h2>
          <ul className="import-summary-list">
            {stageOne ? (
              // Decision 110: only what is saved; no reminder of the stage
              savedSeries.length === 0 &&
              balanceSources.length === 0 && (
                <li>
                  <span className="hint">
                    {!withSeries
                      ? 'Die regelmäßigen Buchungen der Datei schlägt dir die Einrichtung im nächsten Schritt vor.'
                      : series.length === 0
                        ? // Ticket #207: without a series in the file there is nothing to go back for
                          'In dieser Datei gibt es keine regelmäßigen Buchungen, darum speichert der Import nichts.'
                        : 'Du hast nichts zum Speichern gewählt. Mit „Zurück“ kannst du regelmäßige Buchungen in deine Planung übernehmen.'}
                  </span>
                </li>
              )
            ) : stage === 2 ? (
              <li>
                <span>
                  <strong>
                    {allRecurring && taken.length > 0
                      ? taken.length === 1
                        ? '1 regelmäßige Buchung wird'
                        : `${taken.length} regelmäßige Buchungen werden`
                      : `${bookings(taken.length)} ${taken.length === 1 ? 'wird' : 'werden'}`}{' '}
                    übernommen
                  </strong>{' '}
                  <button
                    type="button"
                    className="link-button"
                    aria-expanded={showRows}
                    aria-controls="import-stage2-rows"
                    onClick={() => setShowRows((v) => !v)}
                  >
                    {showRows ? 'Buchungen ausblenden' : 'Buchungen ansehen'}
                  </button>
                </span>
                {restExpenses > 0 && (
                  <span className="hint">
                    Deine übrigen {restExpenses === 1 ? 'Ausgabe zählt' : `${restExpenses} Ausgaben zählen`} als variable
                    Ausgaben.
                  </span>
                )}
                {showRows && (
                  <div className="import-stage2-rows" id="import-stage2-rows">
                    <p className="hint">Hier kannst du einzelne Buchungen trotzdem übernehmen oder abwählen.</p>
                    <ul className="import-list" aria-label="Neue Buchungen">
                      {rows.map((entry) => (
                        <ImportRow
                          key={entry.fingerprint}
                          entry={entry}
                          choice={choiceOf(entry)}
                          categories={categories}
                          suggested={suggestionOf(entry, categories, chosenByKey)}
                          highlighted={false}
                          outsideFilter={false}
                          onJumpToPeer={() => undefined}
                          onChange={(next) => setChoices((current) => ({ ...current, [entry.fingerprint as string]: next }))}
                        />
                      ))}
                    </ul>
                  </div>
                )}
              </li>
            ) : (
              <SummaryBookings
                taken={taken}
                choiceOf={choiceOf}
                withCategories={withCategories}
                noCategory={rest === 'all' ? open.length : 0}
              />
            )}
            {posts.filter(isTicked).length > 0 && (
              <li>
                <strong>
                  Termine von {posts.filter(isTicked).length === 1 ? '1 Posten' : `${posts.filter(isTicked).length} Posten`}{' '}
                  deiner Planung werden abgehakt
                </strong>
                <span className="hint">
                  {posts
                    .filter(isTicked)
                    .map((post) => `${post.description} ${post.entries.length}×`)
                    .join(', ')}
                </span>
              </li>
            )}
            {doubled.length > 0 && (
              <li>
                <strong className="warning">
                  {doubled.length === 1 ? '1 Buchung zählt' : `${doubled.length} Buchungen zählen`} doppelt
                </strong>
                <span className="hint">Der automatische Eintrag bleibt.</span>
              </li>
            )}
            {savedSeries.length > 0 && (
              <li>
                <strong>
                  {savedSeries.length === 1 ? '1 Posten wird' : `${savedSeries.length} Posten werden`} in deiner Planung
                  gespeichert
                </strong>
                <span className="hint">
                  {savedSeries
                    .map((s) => {
                      const value = plannedSeries[s.lines.join()]
                      const name =
                        value === SAVING ? 'Sparrate' : (categories.find((c) => String(c.id) === value)?.path ?? '')
                      return `${s.description}: ${formatEuro(Math.abs(s.amount))} im Monat, ${name}`
                    })
                    .join(' · ')}
                </span>
              </li>
            )}
            {balanceSources.map((source) => (
              <li key={source.key}>
                <strong>
                  Kontostand {formatEuro(source.amount)} am {formatDate(source.date)}
                </strong>
                <span className="hint"> wird eingetragen.</span>
              </li>
            ))}
            {!stageOne && (
              <SummarySkipped preview={preview} unselected={stage === 2 ? 0 : rows.length - selected.length} />
            )}
          </ul>

          {open.length > 0 && (
            <fieldset className="import-rest">
              <legend>
                {open.length === 1 ? '1 Buchung hat' : `${open.length} Buchungen haben`} keine Kategorie. Was soll mit{' '}
                {open.length === 1 ? 'ihr' : 'ihnen'} passieren?
              </legend>
              <label className="import-rest-option">
                <input type="radio" name="import-rest" checked={rest === 'all'} onChange={() => setRest('all')} />
                <span>
                  <strong>Jetzt ohne Kategorie übernehmen</strong>
                  <span className="hint">
                    Sie stehen auf der Übersicht unter „Ohne Kategorie“; die Kategorie kannst du später unter Transaktionen
                    wählen.
                  </span>
                </span>
              </label>
              <label className="import-rest-option">
                <input type="radio" name="import-rest" checked={rest === 'finished'} onChange={() => setRest('finished')} />
                <span>
                  <strong>Jetzt nicht übernehmen</strong>
                  <span className="hint">
                    Importierst du die Datei später noch einmal, siehst du nur noch {open.length === 1 ? 'diese' : `diese ${open.length}`}.
                  </span>
                </span>
              </label>
            </fieldset>
          )}
          {!stageOne && <p className="hint">Unter „Bisherige Importe“ kannst du den Import jederzeit rückgängig machen.</p>}
        </section>
      )}

      <div className="import-footer">
        <ErrorMessage>{error}</ErrorMessage>
        <span
          className={
            (step === 'recurring' && undecided > 0) || (step === 'account' && invalidBalance)
              ? 'import-footer-info warn'
              : 'import-footer-info'
          }
        >
          {step === 'recurring' && undecided > 0
            ? `${undecided === 1 ? 'Noch 1 regelmäßige Buchung' : `Noch ${undecided} regelmäßige Buchungen`} ohne Entscheidung. Speichere sie oder wähle „Nein“, dann geht es weiter.`
            : step === 'account' && invalidBalance
              ? 'Bitte den Kontostand wie 1.234,56 eingeben oder das Feld leeren.'
              : step === 'review' && open.length > 0
              ? `${bookings(open.length)} ohne Kategorie. Du kannst trotzdem weiter.`
              : step === 'summary'
                ? 'Letzter Schritt'
                : `Schritt ${index + 1} von ${steps.length}`}
        </span>
        <span className="import-footer-buttons">
          {index === 0 ? (
            <button type="button" onClick={onCancel}>
              Andere Datei
            </button>
          ) : (
            <button type="button" onClick={() => go(steps[index - 1].value)}>
              Zurück
            </button>
          )}
          {step === 'summary' ? (
            <button type="button" className="primary" disabled={commit.isPending} onClick={() => void handleCommit()}>
              {commitLabel}
            </button>
          ) : (
            <button type="button" className="primary" disabled={(step === 'account' && invalidBalance) || calculating} onClick={goOn}>
              {steps[index + 1].value === 'summary' ? 'Weiter zur Zusammenfassung' : 'Weiter'}
            </button>
          )}
        </span>
      </div>
    </div>
  )
}

/** Decision 109: the rows that are stored, by kind. */
function SummaryBookings({
  taken,
  choiceOf,
  withCategories,
  noCategory,
}: {
  taken: ImportEntry[]
  choiceOf: (entry: ImportEntry) => { category: string }
  withCategories: boolean
  noCategory: number
}) {
  const transfers = taken.filter((entry) => choiceOf(entry).category === TRANSFER).length
  const savings = taken.filter((entry) => choiceOf(entry).category === SAVING).length
  const others = taken.length - transfers - savings
  return (
    <li>
      <strong>{taken.length === 0 ? 'Keine Buchung wird gespeichert.' : `${bookings(taken.length)} kommen in die App`}</strong>
      {taken.length > 0 && (
        <span className="hint">
          {[
            withCategories ? `${others - noCategory} mit Kategorie` : `${others} Einnahmen und Ausgaben`,
            transfers > 0 ? `${transfers === 1 ? '1 Umbuchung' : `${transfers} Umbuchungen`} (zählt nicht)` : '',
            savings > 0 ? `${savings} als Sparen` : '',
            noCategory > 0 ? `${noCategory} ohne Kategorie (stehen auf der Übersicht unter „Ohne Kategorie“)` : '',
          ]
            .filter(Boolean)
            .join(' · ')}
        </span>
      )}
    </li>
  )
}

/** Decisions 108 and 109: what is not taken over, by reason. */
function SummarySkipped({ preview, unselected }: { preview: ImportPreview; unselected: number }) {
  const groups = skippedGroups(preview.entries)
  if (groups.length === 0 && unselected === 0) {
    return null
  }
  return (
    <li>
      <strong>Nicht übernommen</strong>
      <span className="hint">
        {[
          ...groups.map((group) => `${group.entries.length} ${group.label}`),
          unselected > 0
            ? `${unselected} ${unselected === 1 ? 'steht' : 'stehen'} nicht auf „Importieren“`
            : '',
        ]
          .filter(Boolean)
          .join(' · ')}
      </span>
    </li>
  )
}
