import { useState } from 'react'
import { useChangeSetup, useChangeStage } from '../api/account'
import { errorText } from '../api/client'
import type { Me } from '../api/types'
import type { IstStage } from '../api/types'
import { ROUTES } from '../router'
import { clearSetupSession } from '../setupImport'
import { StageChoice } from './StageChoice'
import { needsSwitchDialog } from '../stages'
import { StageSwitchDialog } from './StageSwitchDialog'
import { SetupArea } from './SetupArea'
import { WealthLevelSettings } from './wealth/WealthLevelSettings'

/** US42: Einstellungen › Einrichtung: run the setup wizard again (US40) and choose the tracking stage; the precision of the wealth part (R84). */
export function StageSettings({ me }: { me: Me }) {
  const changeStage = useChangeStage()
  const changeSetup = useChangeSetup()
  const [error, setError] = useState<string | null>(null)
  // Decision 90: a switch from or to stage 1 asks first
  const [asking, setAsking] = useState<IstStage | null>(null)

  async function restart() {
    setError(null)
    clearSetupSession()
    try {
      await changeSetup.mutateAsync(false)
      window.location.hash = ROUTES.setup
    } catch (e) {
      setError(errorText(e, 'Die Einrichtung konnte nicht gestartet werden.'))
    }
  }

  return (
    <div className="stage-settings">
      <SetupArea
        title="Budget"
        action={
          <button type="button" onClick={() => void restart()} disabled={changeSetup.isPending}>
            Budget einrichten
          </button>
        }
      >
        <h3>Wie genau verfolgst du dein Geld?</h3>
        <p className="hint">
          Deine Daten bleiben bei jedem Wechsel erhalten. Beim Wechsel aus Stufe 1 fragt die App, was sie ab dann eintragen
          soll. In Stufe 1 ist die Seite Transaktionen ausgeblendet; die Auswertung zeigt je Stufe mehr.
        </p>
        <StageChoice
          value={me.istStage}
          disabled={changeStage.isPending}
          onChange={(stage) => {
            setError(null)
            if (needsSwitchDialog(me.istStage, stage)) {
              setAsking(stage)
              return
            }
            changeStage.mutate({ stage }, { onError: (e) => setError(errorText(e, 'Die Stufe konnte nicht gespeichert werden.')) })
          }}
        />
        {asking !== null && <StageSwitchDialog from={me.istStage} to={asking} onClose={() => setAsking(null)} />}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
      </SetupArea>
      <WealthLevelSettings level={me.wealthLevel} />
    </div>
  )
}
