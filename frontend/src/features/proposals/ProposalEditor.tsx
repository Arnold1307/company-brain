import { useMutation, useQuery } from '@tanstack/react-query'
import { useEffect, useMemo, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { api, ApiError } from '../../shared/api/client'
import type { Session } from '../../shared/api/client'

type Origin = { kind: 'CHAT' | 'FINDING' | 'CHANGE'; id: number }
type Draft = { title: string; content: string; originalContent: string; path: string; baseCommit: string; origin: Origin }
type GeneratedDraft = Omit<Draft, 'origin'>
type Receipt = { id: number; path: string; branch: string; commit: string }
const STORAGE_KEY = 'open-brain-proposal-draft'

function readSaved(): Draft | null {
  try {
    const value = sessionStorage.getItem(STORAGE_KEY)
    return value ? JSON.parse(value) as Draft : null
  } catch { return null }
}

function originFromSearch(search: string): Origin | null {
  const params = new URLSearchParams(search)
  const kind = params.get('kind')
  const id = Number(params.get('id'))
  return (kind === 'CHAT' || kind === 'FINDING' || kind === 'CHANGE') && Number.isSafeInteger(id) && id > 0 ? { kind, id } : null
}

export default function ProposalEditor() {
  const location = useLocation()
  const navigate = useNavigate()
  const origin = useMemo(() => originFromSearch(location.search), [location.search])
  const session = useQuery({ queryKey: ['session'], queryFn: () => api<Session>('/api/session') })
  const [draft, setDraft] = useState<Draft | null>(() => readSaved())
  const [showPreview, setShowPreview] = useState(false)
  const [error, setError] = useState('')
  const [receipt, setReceipt] = useState<Receipt | null>(null)

  const diff = draft ? [
    ...(draft.originalContent ?? '').split('\n').filter(Boolean).map((line) => `− ${line}`),
    ...draft.content.split('\n').map((line) => `+ ${line}`),
  ].join('\n') : ''

  useEffect(() => {
    if (draft) sessionStorage.setItem(STORAGE_KEY, JSON.stringify(draft))
  }, [draft])

  const generate = useMutation({
    mutationFn: async () => {
      if (!origin) throw new Error('Ursprung fehlt')
      return api<GeneratedDraft>('/api/drafts', { method: 'POST', body: JSON.stringify({ origin, targetPath: draft?.path ?? null }) })
    },
    onSuccess: (result) => {
      const selectedOrigin = origin ?? draft?.origin
      if (!selectedOrigin) { setError('Der Ursprung des Entwurfs fehlt.'); return }
      setDraft({ ...result, origin: selectedOrigin })
      setError('')
    },
    onError: () => setError('Der Entwurf konnte nicht erstellt werden. Bitte versuche es erneut.'),
  })

  const submit = useMutation({
    mutationFn: () => {
      if (!draft) throw new Error('Entwurf fehlt')
      return api<Receipt>('/api/proposals', { method: 'POST', body: JSON.stringify({
        title: draft.title, content: draft.content, path: draft.path, baseCommit: draft.baseCommit,
        origin: `${draft.origin.kind.toLowerCase()}/${draft.origin.id}`,
      }) })
    },
    onSuccess: (value) => {
      setReceipt(value)
      setError('')
      sessionStorage.removeItem(STORAGE_KEY)
      setDraft(null)
    },
    onError: (cause) => {
      const code = cause instanceof ApiError ? cause.problem.code : undefined
      const message = code === 'SECRET_FOUND' ? 'Der Entwurf enthält möglicherweise ein Geheimnis. Entferne es und versuche es erneut.'
        : code === 'NO_WRITE_RIGHTS' ? 'Dein GitLab-Zugang darf im Vault keine Vorschläge anlegen.'
          : code === 'BASE_CHANGED' ? 'Der Vault wurde inzwischen geändert. Aktualisiere den Entwurf und versuche es erneut.'
            : cause instanceof ApiError && cause.status === 401 ? 'Deine Sitzung ist abgelaufen. Melde dich erneut an; der Entwurf bleibt in dieser Sitzung gespeichert.'
              : 'Der Vorschlag konnte nicht übermittelt werden. Der Entwurf wurde gespeichert.'
      setError(message)
    },
  })

  if (session.isPending) return <section className="page"><p role="status">Berechtigung wird geprüft …</p></section>
  if (session.isError || !session.data?.gitlab.canPropose) return <section className="page"><h1>Vorschlag verfassen</h1><p role="alert">Dein GitLab-Zugang darf keine Vorschläge im Vault anlegen.</p><Link to="/proposals">Zur Vorschlagsübersicht</Link></section>

  return <section className="page proposal-editor">
    <Link to="/proposals" className="back-link">← Vorschläge</Link>
    <p className="eyebrow">WISSEN VERBESSERN</p>
    <h1>Vorschlag verfassen</h1>
    <p className="page-lead">Der Entwurf bleibt lokal in dieser Sitzung, bis du ihn ausdrücklich übermittelst.</p>
    {receipt && <p role="status">Vorschlag wurde übermittelt: <a href={receipt.branch}>{receipt.path}</a></p>}
    {!draft && <button type="button" className="button primary" disabled={!origin || generate.isPending} onClick={() => generate.mutate()}>{generate.isPending ? 'Entwurf wird erstellt …' : 'Entwurf erstellen'}</button>}
    {draft && <>
      <label htmlFor="proposal-title">Titel</label>
      <input id="proposal-title" value={draft.title} onChange={(event) => setDraft({ ...draft, title: event.target.value })} />
      <label htmlFor="proposal-path">Vault-Pfad</label>
      <input id="proposal-path" value={draft.path} onChange={(event) => setDraft({ ...draft, path: event.target.value })} />
      <label htmlFor="proposal-content">Inhalt</label>
      <textarea id="proposal-content" aria-label="Inhalt" rows={18} value={draft.content} onChange={(event) => setDraft({ ...draft, content: event.target.value })} />
      <p>Basisstand: <code>{draft.baseCommit.slice(0, 8)}</code></p>
      <button type="button" onClick={() => setShowPreview((value) => !value)}>{showPreview ? 'Editor anzeigen' : 'Änderungen vergleichen'}</button>
      {showPreview && <pre className="proposal-preview" aria-label="Änderungen">{diff}</pre>}
      <div className="proposal-actions">
        <button type="button" onClick={() => navigate('/proposals')}>Später fortsetzen</button>
        <button type="button" className="button primary" disabled={submit.isPending} onClick={() => submit.mutate()}>{submit.isPending ? 'Wird übermittelt …' : 'Vorschlag senden'}</button>
      </div>
    </>}
    {error && <p role="alert">{error}</p>}
  </section>
}
