import { useMutation } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api, apiPaths, ApiError } from '../../shared/api/client'
import type { GitLabConnection } from '../../shared/api/client'

const errors: Record<string, string> = {
  PAT_INVALID: 'GitLab kennt diesen Zugang nicht. Prüfe den Token und versuche es erneut.',
  PAT_EXPIRED: 'Der Zugang ist abgelaufen. Erstelle einen neuen Token in GitLab.',
  SCOPE_MISSING: 'Dem Token fehlt der benötigte read_api-Scope.',
  EMAIL_MISMATCH: 'Der Token gehört zu einem anderen Konto. Bitte wende dich an deine Administration.',
  GITLAB_ACCOUNT_TAKEN: 'Dieses GitLab-Konto ist schon verbunden.',
  GITLAB_UNAVAILABLE: 'GitLab ist gerade nicht erreichbar. Versuche es später erneut.',
}

export default function GitLabStep({ baseUrl, onConnected }: { baseUrl: string; onConnected: (connection: GitLabConnection) => void }) {
  const [pat, setPat] = useState('')
  const [error, setError] = useState('')
  const connect = useMutation({
    mutationFn: () => api<GitLabConnection>(apiPaths.gitlabConnection, { method: 'PUT', body: JSON.stringify({ pat }) }),
    onSuccess: onConnected,
    onError: (cause) => setError(cause instanceof ApiError ? errors[cause.problem.code ?? ''] ?? 'Der Zugang konnte nicht geprüft werden.' : 'GitLab ist gerade nicht erreichbar.'),
    onSettled: () => setPat(''),
  })
  const guide = new URL('/-/user_settings/personal_access_tokens?name=Open%20Brain&scopes=read_api,write_repository', baseUrl)
  return <section aria-labelledby="onboarding-title">
    <p className="eyebrow">SCHRITT 2 VON 5</p><h1 id="onboarding-title">GitLab verbinden</h1>
    <p className="page-lead">Dein persönlicher Zugang begrenzt, welche Projekte Open Brain für dich lesen darf.</p>
    <p><a href={guide.href} target="_blank" rel="noreferrer">Token in GitLab erstellen – read_api und write_repository</a></p>
    <label className="field" htmlFor="gitlab-pat">Personal Access Token
      <input id="gitlab-pat" type="password" autoComplete="new-password" value={pat} onChange={(event) => setPat(event.target.value)} />
    </label>
    <p>Der Token wird geprüft und verschlüsselt gespeichert. Er wird danach nie wieder angezeigt.</p>
    {error && <p role="alert" className="form-error">{error}</p>}
    <button className="button primary" type="button" disabled={!pat || connect.isPending} onClick={() => { setError(''); connect.mutate() }}>{connect.isPending ? 'Wird geprüft …' : 'Zugang prüfen'}</button>
    <Link className="button" to="/help">Hilfe zur Verbindung</Link>
  </section>
}
