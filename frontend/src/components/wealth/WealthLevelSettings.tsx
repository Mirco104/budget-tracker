import { useState } from 'react'
import { useChangeWealthLevel, useChangeWealthSetup } from '../../api/account'
import { errorText } from '../../api/client'
import type { WealthLevel } from '../../api/types'
import { ROUTES } from '../../router'
import { switchedMessage, switchText, wealthLevelName } from '../../wealthLevels'
import { Dialog } from '../ui/Dialog'
import { ErrorMessage } from '../ui/ErrorMessage'
import { Toast } from '../ui/Toast'
import { SetupArea } from '../SetupArea'
import { HoldingsDialog } from './HoldingsDialog'
import { useOneAtATime } from './useOneAtATime'
import { WealthLevelChoice } from './WealthLevelChoice'

/** R84: Einstellungen › Einrichtung: another precision; from Gesamtwert upwards the holdings are entered first. The setup starts again from here (R85). */
export function WealthLevelSettings({ level }: { level: WealthLevel }) {
  const [asking, setAsking] = useState<WealthLevel | null>(null)
  const [toast, setToast] = useState<string | null>(null)
  const changeSetup = useChangeWealthSetup()
  const close = () => setAsking(null)
  async function restart() {
    try {
      await changeSetup.mutateAsync(false)
      window.location.hash = ROUTES.wealthSetup
    } catch {
      // The error stands below the button
    }
  }
  const done = (to: WealthLevel) => {
    setAsking(null)
    setToast(switchedMessage(to))
  }
  return (
    <SetupArea
      title="Vermögen"
      action={
        <button type="button" disabled={changeSetup.isPending} onClick={() => void restart()}>
          Vermögen einrichten
        </button>
      }
    >
      <h3>Wie genau verfolgst du dein Vermögen?</h3>
      <ErrorMessage>{changeSetup.isError && errorText(changeSetup.error, 'Die Einrichtung konnte nicht gestartet werden.')}</ErrorMessage>
      <WealthLevelChoice value={level} onChange={setAsking} />
      {asking !== null &&
        (level === 'TOTAL' && asking !== 'TOTAL' ? (
          <HoldingsDialog level={asking} onClose={close} onDone={() => done(asking)} />
        ) : (
          <SwitchDialog from={level} to={asking} onClose={close} onDone={() => done(asking)} />
        ))}
      {toast !== null && <Toast message={toast} onDone={() => setToast(null)} />}
    </SetupArea>
  )
}

function SwitchDialog({ from, to, onClose, onDone }: {
  from: WealthLevel
  to: WealthLevel
  onClose: () => void
  onDone: () => void
}) {
  const change = useChangeWealthLevel()
  const oneAtATime = useOneAtATime()

  async function confirm() {
    await oneAtATime(async () => {
      try {
        await change.mutateAsync(to)
        onDone()
      } catch {
        // The error stands above the buttons
      }
    })
  }

  return (
    <Dialog title={`Zu „${wealthLevelName(to)}“ wechseln?`} onClose={onClose}>
      <div className="booking-form">
        <div className="w-effect neutral">
          <b>{switchText(from, to)}</b>
        </div>
        <div className="dialog-actions">
          <ErrorMessage>{change.isError && errorText(change.error, 'Der Wechsel konnte nicht gespeichert werden.')}</ErrorMessage>
          <div />
          <div className="dialog-buttons">
            <button type="button" onClick={onClose}>
              Abbrechen
            </button>
            <button type="button" className="primary" data-first-focus="" disabled={change.isPending} onClick={() => void confirm()}>
              Wechseln
            </button>
          </div>
        </div>
      </div>
    </Dialog>
  )
}
