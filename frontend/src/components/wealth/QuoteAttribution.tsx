import { useQuoteSources } from '../../api/wealth'

/** The pages of the sources for their attribution; CoinGecko asks for this wording with a link (terms 4.1.3). */
const LINKS: Record<string, string> = {
  CoinGecko: 'https://www.coingecko.com/en/api',
}

/** Section 28.5: the attribution of every quote source that is on; nothing without one. */
export function QuoteAttribution({ className = 'quote-attribution' }: { className?: string }) {
  const data = useQuoteSources().data
  const sources = data?.sources ?? []
  // Decision 128: a source of past prices is named too (no link asked for)
  const history = (data?.history ?? []).filter((name) => !sources.includes(name))
  if (sources.length === 0) {
    return null
  }
  return (
    <span className={className}>
      {sources.map((name) =>
        LINKS[name] ? (
          <a key={name} href={LINKS[name]} target="_blank" rel="noopener noreferrer">
            Data provided by {name}
          </a>
        ) : (
          <span key={name}>Kurse: {name}</span>
        ),
      )}
      {history.map((name) => (
        <span key={name}>Kurse: {name}</span>
      ))}
    </span>
  )
}
