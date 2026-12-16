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

const gitLabErrorMessages: Record<string, string> = {
  GITLAB_PAT_INVALID: 'GitLab akzeptiert diesen Zugriffstoken nicht. Prüfe, ob er korrekt kopiert wurde und auf die Projekte zugreifen darf.',
  GITLAB_PAT_EXPIRED: 'Dieser Zugriffstoken ist abgelaufen. Erstelle in GitLab einen neuen und versuche es erneut.',
  GITLAB_SCOPE_MISSING: 'Dem Zugriffstoken fehlen Leserechte. Aktiviere in GitLab die Berechtigungen read_api und read_repository.',
  GITLAB_UNREACHABLE: 'GitLab ist unter dieser Adresse nicht erreichbar. Prüfe die Adresse und deine Netzwerkverbindung.',
  SETUP_CODE_INVALID: 'Der Einrichtungscode stimmt nicht. Prüfe ihn und gib ihn oben erneut ein.',
  TOO_MANY_ATTEMPTS: 'Zu viele Versuche. Warte 15 Minuten und versuche es dann erneut.',
}

export default function GitLabStep({
  mode = 'setup',
  setupCode = '',
  codeRequired = false,
  sources = {},
  initialUrl = 'https://gitlab.com',
  onCompleted,
}: Props) {
  const urlFromEnv = sources.GITLAB_URL === 'ENV'
  const urlFromDatabase = sources.GITLAB_URL === 'DB'
  const patFromEnv = sources.GITLAB_PAT === 'ENV'
  const patFromDatabase = sources.GITLAB_PAT === 'DB'
  const patConfigured = patFromEnv || patFromDatabase
  const [url, setUrl] = useState(
    mode === 'setup' && (urlFromEnv || urlFromDatabase) ? '' : initialUrl,
  )
  const [pat, setPat] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [verifiedUser, setVerifiedUser] = useState<string | null>(null)

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError(null)
    const tokenToSend = pat.trim()
    setSubmitting(true)
    try {
      const endpoint = mode === 'admin' ? apiPaths.adminGitLab : apiPaths.setupGitLab
      const headers: Record<string, string> = {}
      if (mode === 'setup' && setupCode) {
        headers['X-Setup-Code'] = setupCode
      }
      const res = await api<{ username: string }>(endpoint, {
        method: 'POST',
        headers,
        body: JSON.stringify({ url: url.trim(), pat: tokenToSend }),
      })
      setPat('')
      setVerifiedUser(res.username)
      onCompleted()
    } catch (err) {
      if (err instanceof ApiError) {
        const code = err.problem.code ?? ''
        setError(gitLabErrorMessages[code] ?? err.problem.detail ?? 'GitLab-Verbindung konnte nicht geprüft werden.')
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
        Verbinde GitLab, damit Open Brain die ausgewählten Wissens- und Codeprojekte lesen kann. Erstelle dafür in GitLab einen Zugriffstoken mit den Leserechten <code>read_api</code> und <code>read_repository</code>.
      </p>
      <p className="setup-help">
        Der Token wird beim Speichern verschlüsselt abgelegt und danach nicht erneut angezeigt. Für GitLab.com ist die Adresse
        {' '}<code>https://gitlab.com</code>; bei einer eigenen GitLab-Installation verwendest du deren Serveradresse.
      </p>
      <form onSubmit={handleSubmit} className="stack">
        <label className="field">
          GitLab-Adresse
          <input
            type="url"
            aria-label="GitLab-Adresse"
            value={url}
            placeholder={
              urlFromEnv
                ? 'In der Serverkonfiguration festgelegt'
                : urlFromDatabase
                  ? 'Leer lassen, um die gespeicherte Adresse zu verwenden'
                  : undefined
            }
            disabled={urlFromEnv}
            onChange={(e) => setUrl(e.target.value)}
            required={!urlFromEnv && !urlFromDatabase}
          />
          {urlFromEnv && <small>{texts.fromEnvironment}; die Serveradresse wird unverändert verwendet.</small>}
          {urlFromDatabase && <small>Leer lassen, um die gespeicherte Adresse weiterzuverwenden, oder eine neue Adresse eingeben.</small>}
        </label>
        <label className="field">
          GitLab-Zugriffstoken
          <input
            type="password"
            aria-label="GitLab-Zugriffstoken"
            value={pat}
            disabled={patFromEnv}
            onChange={(e) => setPat(e.target.value)}
            autoComplete="off"
            required={!patConfigured}
          />
          {patFromEnv ? (
            <small>{texts.fromEnvironment}; der vorhandene Token wird weiterverwendet.</small>
          ) : patFromDatabase && !pat.trim() ? (
            <small>Leer lassen, um den gespeicherten Token weiterzuverwenden.</small>
          ) : (
            <small>Wird nur zum Prüfen und Speichern übertragen.</small>
          )}
        </label>
        {mode === 'setup' && codeRequired && (
          <p role="status">Bitte zuerst den Einrichtungscode oben übernehmen.</p>
        )}
        {verifiedUser && <p role="status">Verbunden als @{verifiedUser}</p>}
        {error && <p role="alert">{error}</p>}
        <button
          type="submit"
          className="button primary"
          disabled={submitting || (mode === 'setup' && codeRequired) || (!patConfigured && !pat.trim())}
        >
          {mode === 'admin' ? 'GitLab prüfen & speichern' : 'Weiter'}
        </button>
      </form>
    </section>
  )
}
