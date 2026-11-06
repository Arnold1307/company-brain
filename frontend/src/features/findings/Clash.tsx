import { quoteEvidence, type FindingEvidence } from './types'

export default function Clash({ evidence }: { evidence: FindingEvidence[] }) {
  const quotes = quoteEvidence(evidence)
  if (quotes.length < 2) return <div className="clash-single">Passt nicht zusammen</div>
  return <div className="finding-clash" aria-label="Gegenübergestellte Belege">
    {quotes.slice(0, 2).map((quote, index) => <blockquote key={`${quote.source}-${quote.path}-${index}`}>
      <p>„{quote.text}“</p>
      <footer>{quote.path} · {quote.ref} · {quote.commit.slice(0, 8)}</footer>
    </blockquote>)}
  </div>
}
