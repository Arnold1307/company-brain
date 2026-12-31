import { quoteEvidence, type FindingEvidence } from './types'
import { texts } from '../../shared/texts.de'

export default function Clash({ evidence, difference }: { evidence: FindingEvidence[]; difference?: string | null }) {
  const quotes = quoteEvidence(evidence)
  if (quotes.length === 0) return null
  const [first, second] = quotes
  return <div className="finding-clash" aria-label="Gegenübergestellte Belege">
    <blockquote>
      <p>„{first.text}“</p>
      <footer>{first.path} · {first.ref} · {(typeof first.commit === 'string' ? first.commit : first.commit.value).slice(0, 8)}</footer>
    </blockquote>
    {second && difference?.trim() && <p className="clash-middle"><span>{texts.findingTextDifference}: </span><span>{difference.trim()}</span></p>}
    {second && <blockquote>
      <p>„{second.text}“</p>
      <footer>{second.path} · {second.ref} · {(typeof second.commit === 'string' ? second.commit : second.commit.value).slice(0, 8)}</footer>
    </blockquote>}
  </div>
}
