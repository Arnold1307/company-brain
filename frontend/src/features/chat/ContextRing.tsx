import { texts } from '../../shared/texts.de'

export type RingBudgetInput = {
  questionChars: number
  circleChars: number
  uploadCount: number
  webSearch: boolean
}

const MAX_BUDGET = 40_000
const SYSTEM_PROMPT_CHARS = 1_600
const UPLOAD_ESTIMATE_CHARS = 3_000
const WEB_SEARCH_CHARS = 2_500

export function calculateContextRing(input: RingBudgetInput) {
  const system = SYSTEM_PROMPT_CHARS
  const circle = Math.max(0, input.circleChars)
  const uploads = Math.max(0, input.uploadCount) * UPLOAD_ESTIMATE_CHARS
  const web = input.webSearch ? WEB_SEARCH_CHARS : 0
  const question = Math.max(0, input.questionChars)
  const used = Math.min(MAX_BUDGET, system + circle + uploads + web + question)
  const percent = Math.round((used / MAX_BUDGET) * 100)
  return {
    used,
    max: MAX_BUDGET,
    percent,
    segments: [
      { key: 'system', label: 'System-Prompt', chars: system },
      { key: 'circle', label: 'Kontext-Zirkel', chars: circle },
      { key: 'uploads', label: 'Ad-hoc-Uploads', chars: uploads },
      { key: 'web', label: 'Websuche', chars: web },
      { key: 'question', label: 'Frage', chars: question },
    ],
  }
}

export default function ContextRing(props: RingBudgetInput) {
  const budget = calculateContextRing(props)
  return (
    <section className="context-ring" aria-label={texts.contextRingTitle}>
      <header className="context-ring-header">
        <strong>{texts.contextRingTitle}</strong>
        <span data-testid="context-ring-usage">
          {budget.used} / {budget.max} Zeichen ({budget.percent} %)
        </span>
      </header>
      <progress value={budget.used} max={budget.max} aria-label="Kontext-Auslastung" />
      <ul className="context-ring-segments">
        {budget.segments.map((seg) => (
          <li key={seg.key}>
            <span>{seg.label}:</span> <b>{seg.chars}</b>
          </li>
        ))}
      </ul>
    </section>
  )
}
