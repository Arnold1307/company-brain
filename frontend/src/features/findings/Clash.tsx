import { quoteEvidence, type FindingEvidence } from './types'

export default function Clash({ evidence, difference }: { evidence: FindingEvidence[]; difference?: string | null }) {
  const quotes = quoteEvidence(evidence)
  if (quotes.length < 2) return <div className="clash-single">Passt nicht zusammen</div>
  const [first, second] = quotes
  return <div className="finding-clash" aria-label="Gegenübergestellte Belege">
    <blockquote>
      <p>„{first.text}“</p>
      <footer>{first.path} · {first.ref} · {first.commit.slice(0, 8)}</footer>
    </blockquote>
    <p className="clash-middle">{difference?.trim() || 'passt nicht zusammen'}</p>
    <blockquote>
      <p>„{second.text}“</p>
      <footer>{second.path} · {second.ref} · {second.commit.slice(0, 8)}</footer>
    </blockquote>
  </div>
}
