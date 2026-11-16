import { useState, type FormEvent } from 'react'
import { api } from '../../shared/api/client'
import { renderMarkdown } from '../../shared/markdown/renderMarkdown'
import { texts } from '../../shared/texts.de'

type ResolvedWikiRef = {
  ref: string
  projectId: number
  projectPath: string
  page: string
  anchor: string | null
  sha: string
  latestSha: string
  content: string
  changedSince: boolean
}

export default function WikiPage() {
  const [refInput, setRefInput] = useState('')
  const [sinceInput, setSinceInput] = useState('')
  const [resolved, setResolved] = useState<ResolvedWikiRef | null>(null)
  const [error, setError] = useState('')

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!refInput.trim()) return
    setError('')
    try {
      const params = new URLSearchParams({ ref: refInput.trim() })
      if (sinceInput.trim()) params.set('since', sinceInput.trim())
      const data = await api<ResolvedWikiRef>(`/api/ref?${params.toString()}`)
      setResolved(data)
    } catch {
      setResolved(null)
      setError('Wiki-Ref konnte nicht aufgelöst werden oder Quelle ist nicht freigegeben.')
    }
  }

  return (
    <div className="page wiki-page">
      <h1>{texts.wikiTitle}</h1>
      <p>Commit-genaue Code-Wiki-Referenz auflösen (`[projekt/]openwiki/seite.md[#anker][@sha]`):</p>
      <form onSubmit={(e) => void submit(e)}>
        <label htmlFor="wiki-ref-input">Wiki-Ref</label>
        <input
          id="wiki-ref-input"
          value={refInput}
          onChange={(e) => setRefInput(e.target.value)}
          placeholder="sdlc/service/openwiki/quickstart.md#retry-handling"
        />

        <label htmlFor="wiki-since-input">Vergleichs-Commit (optional)</label>
        <input
          id="wiki-since-input"
          value={sinceInput}
          onChange={(e) => setSinceInput(e.target.value)}
          placeholder="40-stelliger Commit-SHA"
        />

        <button type="submit" disabled={!refInput.trim()}>
          Referenz auflösen
        </button>
      </form>

      {error && <p role="alert">{error}</p>}

      {resolved && (
        <article className="wiki-resolved" aria-label="Aufgelöste Wiki-Referenz">
          <header>
            <h2>
              {resolved.projectPath} · {resolved.page}
            </h2>
            <p>
              Commit: <code>{resolved.sha}</code> (aktuell: <code>{resolved.latestSha}</code>) ·{' '}
              <strong>{resolved.changedSince ? 'Geändert seit Referenz-Stand' : 'Unverändert'}</strong>
            </p>
          </header>
          {renderMarkdown(resolved.content, () => null)}
        </article>
      )}
    </div>
  )
}
