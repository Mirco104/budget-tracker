import { useEffect, useState, type ChangeEvent } from 'react'
import { useDeleteTransaction } from '../api/transactions'
import { useMe } from '../api/auth'
import { useBankAccounts } from '../api/bankAccounts'
import { useCategories } from '../api/categories'
import { errorText } from '../api/client'
import { useDeleteImport, useImports, usePreviewImport, type ImportBatch, type ImportPreview, type MissingAuto } from '../api/imports'
import { addSetupImport, isSetupOpen } from '../setupImport'
import { Icon } from '../components/ui/Icon'
import { PageHeader } from '../components/ui/PageHeader'
import { currentMonth, formatDate, formatDateTime, formatSigned } from '../format'
import { ROUTES, transactionsPeriodHref } from '../router'
import { Loading } from '../components/ui/Loading'
import { setImportOpen } from '../importSession'
import { ImportWizard } from './import/ImportWizard'

/** A stored import with "Rückgängig", which asks once more (US34). */
function BatchRow({ batch }: { batch: ImportBatch }) {
  const remove = useDeleteImport()
  const [confirming, setConfirming] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleDelete() {
    setError(null)
    try {
      await remove.mutateAsync(batch.id)
    } catch (e) {
      setError(errorText(e, 'Rückgängig machen fehlgeschlagen.'))
      setConfirming(false)
    }
  }

  return (
    <li className="import-batch" aria-label={`Import vom ${formatDateTime(batch.createdAt)}`}>
      <span className="import-batch-main">
        <span>
          {batch.profileLabel} · {batch.count === 1 ? '1 Buchung' : `${batch.count} Buchungen`}
        </span>
        <span className="hint">
          {formatDateTime(batch.createdAt)} · <a href={transactionsPeriodHref(batch.firstDate, batch.lastDate)}>
            {formatDate(batch.firstDate)} bis {formatDate(batch.lastDate)}
          </a>
        </span>
      </span>
      {confirming ? (
        <span className="dialog-actions confirm" role="group" aria-label="Rückgängig bestätigen">
          <span>Alle Buchungen dieses Imports löschen?</span>
          <span className="dialog-buttons">
            <button type="button" onClick={() => setConfirming(false)} disabled={remove.isPending}>
              Abbrechen
            </button>
            <button type="button" className="danger" onClick={() => void handleDelete()} disabled={remove.isPending}>
              Endgültig löschen
            </button>
          </span>
        </span>
      ) : (
        <button type="button" onClick={() => setConfirming(true)}>
          Rückgängig
        </button>
      )}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
    </li>
  )
}

/**
 * Transaktionen › Importieren (US33, US34): upload a CSV file of C24, Trade Republic, N26, the Sparkasse, the
 * VR-Bank, the Deutsche Bank or PayPal, check the preview and take the rows over; earlier imports can be undone.
 */
export function ImportPage() {
  // US40: during the setup the import leads back to the wizard
  const me = useMe()
  const accounts = useBankAccounts()
  const categories = useCategories(currentMonth())
  const imports = useImports()
  const upload = usePreviewImport()
  const [chosenFile, setChosenFile] = useState<File | null>(null)
  const [preview, setPreview] = useState<ImportPreview | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [done, setDone] = useState<{ message: string; batch: ImportBatch | null } | null>(null)
  // P6: automatic entries the file did not contain; the user deletes or keeps each one
  const [missing, setMissing] = useState<MissingAuto[]>([])
  const deleteTransaction = useDeleteTransaction()
  // Ticket #242: the stage the open import was started with; when it changes the import starts again
  const stage = me.data?.istStage
  const [startStage, setStartStage] = useState<number | undefined>(undefined)
  const [restarted, setRestarted] = useState(false)
  if (preview !== null && stage !== undefined && stage !== startStage) {
    // set while rendering (no effect), so the wizard never shows the old choices with the new stage
    setStartStage(stage)
    setRestarted(startStage !== undefined)
  }

  // Ticket #183: a read file keeps the page mounted while the user looks at other pages; it ends with the preview
  useEffect(() => {
    setImportOpen(preview !== null)
  }, [preview])
  useEffect(() => () => setImportOpen(false), [])

  async function read(file: File, chosen?: Record<string, number | null>) {
    const result = await upload.mutateAsync({ file, accounts: chosen })
    // Decision 91: during the setup the file's suggestions are kept for the later steps
    if ((me.data && !me.data.setupDone) || isSetupOpen()) {
      addSetupImport(result)
    }
    setPreview(result)
    return result
  }

  async function handleFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) {
      return
    }
    setError(null)
    setDone(null)
    setPreview(null)
    try {
      await read(file)
      setChosenFile(file)
      setStartStage(me.data?.istStage)
      setRestarted(false)
    } catch (e) {
      setError(errorText(e, 'Die Datei konnte nicht gelesen werden.'))
    }
  }

  // Already alphabetical from the backend (decision 38)
  const activeCategories = (categories.data ?? []).filter((category) => !category.archived)
  const ready = accounts.data !== undefined && categories.data !== undefined
  const inSetup = (me.data != null && !me.data.setupDone) || isSetupOpen()

  return (
    <section>
      <PageHeader title="Importieren">
        {preview && (
          <button type="button" onClick={() => setPreview(null)}>
            Abbrechen
          </button>
        )}
        {inSetup ? (
          <a className="button-link" href={`${ROUTES.setup}/2`}>
            Zurück zur Einrichtung
          </a>
        ) : me.data?.istStage === 1 ? (
          // R39: stage 1 has no page Transaktionen
          <a className="button-link" href={ROUTES.planning}>
            Zur Planung
          </a>
        ) : (
          <a className="button-link" href={ROUTES.transactions}>
            Zu den Transaktionen
          </a>
        )}
      </PageHeader>

      {!preview && (
        <section className="card import-upload" aria-label="Datei wählen">
          <p>
            CSV-Export deiner Bank hochladen. Unterstützt werden C24, Trade Republic, N26, die Sparkasse (alle vier
            CSV-Exporte), die VR-Bank (Volks- und Raiffeisenbanken), die Deutsche Bank (Kontoumsätze) und PayPal
            (Aktivitäten). Die Datei wird nur gelesen und nicht gespeichert; vorgemerkte Umsätze werden übersprungen.
          </p>
          <label className="button-link primary file-button">
            <Icon name="plus" size={18} />
            CSV-Datei wählen
            <input type="file" accept=".csv,text/csv" className="visually-hidden" onChange={(e) => void handleFile(e)} />
          </label>
          {upload.isPending && <Loading text="Lese Datei …" inline />}
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          {done && (
            <p className="success" role="status">
              {done.message}{' '}
              {done.batch && (
                <a href={transactionsPeriodHref(done.batch.firstDate, done.batch.lastDate)}>In den Transaktionen ansehen</a>
              )}
            </p>
          )}
          {missing.length > 0 && (
            <div className="card import-missing" aria-label="Nicht in der Datei">
              <h3>Automatisch eingetragen, aber nicht in der Datei</h3>
              <ul className="item-list">
                {missing.map((entry) => (
                  <li key={entry.id} className="account-row">
                    <span className="item-main">
                      <span className="item-name">{entry.description}</span>
                      <span className="tx-meta">
                        {formatDate(entry.date)} · {entry.accountName}
                      </span>
                    </span>
                    <span className="item-amount">{formatSigned(entry.amount)}</span>
                    <button
                      type="button"
                      className="danger"
                      onClick={() =>
                        void deleteTransaction
                          .mutateAsync(entry.id)
                          .then(() => setMissing((current) => current.filter((m) => m.id !== entry.id)))
                      }
                    >
                      Eintrag löschen
                    </button>
                    <button type="button" onClick={() => setMissing((current) => current.filter((m) => m.id !== entry.id))}>
                      Behalten
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </section>
      )}

      {preview && restarted && (
        <p className="hint" role="status">
          Deine Stufe hat sich geändert, darum beginnt der Import neu.
        </p>
      )}
      {preview && ready && (
        <ImportWizard
          key={`${startStage}:${preview.entries.map((entry) => entry.fingerprint ?? entry.line).join()}`}
          preview={preview}
          accounts={accounts.data}
          categories={activeCategories}
          inSetup={inSetup}
          onAccounts={(chosen) => read(chosenFile as File, chosen)}
          onDone={(message, batch, missingAuto) => {
            setPreview(null)
            // US40: in stage 1 the setup goes on with the suggestions of the file
            if (inSetup && me.data?.istStage === 1) {
              window.location.hash = `${ROUTES.setup}/2`
              return
            }
            setDone({ message, batch })
            setMissing(missingAuto)
          }}
          onCancel={() => setPreview(null)}
        />
      )}

      {imports.data && imports.data.length > 0 && (
        <section className="card settings-card" aria-labelledby="imports-title">
          <h2 id="imports-title">Bisherige Importe</h2>
          <ul className="import-batches">
            {imports.data.map((batch) => (
              <BatchRow key={batch.id} batch={batch} />
            ))}
          </ul>
        </section>
      )}
    </section>
  )
}
