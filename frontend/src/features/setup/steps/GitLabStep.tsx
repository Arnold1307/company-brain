import { useState } from 'react'
import { api, apiPaths, ApiError } from '../../../shared/api/client'
import { texts } from '../../../shared/texts.de'

type Props = {
  mode?: 'setup' | 'admin'
  setupCode?: string
  codeRequired?: boolean
  sources?: Record<string, 'ENV' | 'DB' | 'DEFAULT'>
  initialUrl?: string
  onCompleted: () => void
}

export default function GitLabStep({
  mode = 'setup',
  setupCode = '',
  codeRequired = false,
  sources = {},
  initialUrl = 'https://gitlab.com',
  onCompleted,
}: Props) {
  const [url, setUrl] = useState(initialUrl)
  const [pat, setPat] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [verifiedUser, setVerifiedUser] = useState<string | null>(null)

  const urlFromEnv = sources.GITLAB_URL === 'ENV'
  const patFromEnv = sources.GITLAB_PAT === 'ENV'

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError(null)
    const tokenToSend = pat.trim()
    setPat('')
    setSubmitting(true)
    try {
      const endpoint = mode === 'admin' ? '/api/admin/settings/gitlab' : apiPaths.setupGitLab
      const headers: Record<string, string> = {}
      if (mode === 'setup' && setupCode) {
        headers['X-Setup-Code'] = setupCode
      }
      const res = await api<{ username: string }>(endpoint, {
        method: 'POST',
        headers,
        body: JSON.stringify({ url: url.trim(), pat: tokenToSend }),
      })
      setVerifiedUser(res.username)
      onCompleted()
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.problem.detail ?? 'GitLab-Verbindung konnte nicht geprüft werden.')
      } else {
        setError('GitLab-Verbindung konnte nicht geprüft werden.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section>
      {mode === 'setup' && <p className="eyebrow">SCHRITT 2 VON 5</p>}
      <h1>GitLab verbinden</h1>
      <p className="page-lead">
        Hinterlege den GitLab-Service-PAT mit den Berechtigungen <code>read_api</code> und <code>read_repository</code>.
      </p>
      <form onSubmit={handleSubmit} className="stack">
        <label className="field">
          GitLab-Adresse
          <input
            type="url"
            aria-label="GitLab-Adresse"
            value={url}
            disabled={urlFromEnv}
            onChange={(e) => setUrl(e.target.value)}
            required
          />
          {urlFromEnv && <small>{texts.fromEnvironment}</small>}
        </label>
        <label className="field">
          Personal Access Token (PAT)
          <input
            type="password"
            aria-label="Personal Access Token (PAT)"
            value={pat}
            disabled={patFromEnv}
            onChange={(e) => setPat(e.target.value)}
            autoComplete="off"
            required={!patFromEnv}
          />
          {patFromEnv && <small>{texts.fromEnvironment}</small>}
        </label>
        {mode === 'setup' && codeRequired && (
          <p role="status">Bitte zuerst den Einrichtungscode oben übernehmen.</p>
        )}
        {verifiedUser && <p role="status">Verbunden als @{verifiedUser}</p>}
        {error && <p role="alert">{error}</p>}
        <button
          type="submit"
          className="button primary"
          disabled={submitting || (mode === 'setup' && codeRequired) || (!patFromEnv && !pat.trim())}
        >
          {mode === 'admin' ? 'GitLab prüfen & speichern' : 'Weiter'}
        </button>
      </form>
    </section>
  )
}
