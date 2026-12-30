import type { ForecastAccount } from '../../api/types'
import { shortageText } from '../../labels'
import { InfoTip } from '../ui/InfoTip'

/** R103: a small "!" beside the name of the account, with the first shortage on hover, focus or tap. */
export function ShortageHint({ shortage }: { shortage: NonNullable<ForecastAccount['forecast']>['shortage'] }) {
  return (
    shortage && (
      <InfoTip label="Hinweis zum Kontostand" warn>
        {shortageText(shortage.from, shortage.lowest, shortage.limit)}
      </InfoTip>
    )
  )
}
