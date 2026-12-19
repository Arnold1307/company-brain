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
  const [isResolving, setIsResolving] = useState(false)

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!refInput.trim()) return
    setError('')
    setIsResolving(true)
    try {
      const params = new URLSearchParams({ ref: refInput.trim() })
      if (sinceInput.trim()) params.set('since', sinceInput.trim())
      const data = await api<ResolvedWikiRef>(`/api/ref?${params.toString()}`)
      setResolved(data)
    } catch {
      setResolved(null)
      setError('Diese Referenz ist nicht verfügbar. Prüfe den Projektpfad, den Commit und deine Quellenfreigabe.')
    } finally {
      setIsResolving(false)
    }
  }

  return (
    <div className="page wiki-page">
      <header className="page-heading wiki-heading">
        <p className="eyebrow">CODE-WIKI</p>
        <h1>{texts.wikiTitle}</h1>
        <p className="page-lead">Öffne eine Wissensseite exakt in dem Stand, auf den dein Projekt verweist.</p>
      </header>

      <section className="wiki-resolver" aria-labelledby="wiki-resolver-title" aria-busy={isResolving}>
        <div className="wiki-resolver-heading">
          <span className="wiki-resolver-icon" aria-hidden="true">⌕</span>
          <div>
            <h2 id="wiki-resolver-title">Referenz auflösen</h2>
            <p>Füge eine Wiki-Referenz ein. Optional kannst du sie mit einem älteren Commit vergleichen.</p>
          </div>
        </div>
        <form className="wiki-resolver-form" onSubmit={(e) => void submit(e)}>
          <label className="wiki-field wiki-field-primary" htmlFor="wiki-ref-input">
            <span>Wiki-Referenz</span>
            <input
              id="wiki-ref-input"
              value={refInput}
              onChange={(e) => setRefInput(e.target.value)}
              placeholder="projekt/wiki/seite.md#abschnitt@commit"
              autoComplete="off"
              spellCheck={false}
              required
            />
            <small>Beispiel: sdlc/service/wiki/quickstart.md#retry-handling</small>
          </label>
          <label className="wiki-field" htmlFor="wiki-since-input">
            <span>Vergleichs-Commit <em>Optional</em></span>
            <input
              id="wiki-since-input"
              value={sinceInput}
              onChange={(e) => setSinceInput(e.target.value)}
              placeholder="40-stelliger Commit-SHA"
              autoComplete="off"
              spellCheck={false}
            />
            <small>Zeigt, ob sich die Seite seit diesem Stand verändert hat.</small>
          </label>
          <div className="wiki-form-actions">
            <p>Nur für deine freigegebenen Projekte sichtbar.</p>
            <button className="button primary" type="submit" disabled={!refInput.trim() || isResolving}>
              {isResolving ? 'Wird aufgelöst …' : 'Referenz öffnen'}
              {!isResolving && <span aria-hidden="true">→</span>}
            </button>
          </div>
        </form>
        {error && <p className="wiki-error" role="alert">{error}</p>}
        {isResolving && <p className="wiki-status" role="status">Referenz und Zugriffsrechte werden geprüft …</p>}
      </section>

      {resolved && (
        <article className="wiki-resolved" aria-label="Aufgelöste Wiki-Referenz">
          <header className="wiki-result-header">
            <div>
              <p className="eyebrow">AUFGELÖSTE REFERENZ</p>
              <h2><span>{resolved.projectPath}</span><span aria-hidden="true">/</span>{resolved.page}</h2>
            </div>
            <span className={`wiki-change-status${resolved.changedSince ? ' changed' : ''}`}>
              <span aria-hidden="true">{resolved.changedSince ? '!' : '✓'}</span>
              {resolved.changedSince ? 'Geändert' : 'Unverändert'}
            </span>
          </header>
          <dl className="wiki-commit-meta">
            <div><dt>Referenz-Commit</dt><dd><code>{resolved.sha}</code></dd></div>
            <div><dt>Aktueller Stand</dt><dd><code>{resolved.latestSha}</code></dd></div>
            <div><dt>Vergleich</dt><dd>{resolved.changedSince ? 'Unterschiede gefunden' : 'Kein Unterschied'}</dd></div>
          </dl>
          <div className="wiki-document">
            {renderMarkdown(resolved.content, () => null)}
          </div>
        </article>
      )}
    </div>
  )
}
