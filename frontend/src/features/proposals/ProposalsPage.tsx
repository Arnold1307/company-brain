import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { api } from '../../shared/api/client'

export type FileDiff = { oldPath: string; newPath: string; newFile: boolean; deletedFile: boolean; renamedFile: boolean; truncated: boolean; diff: string }
export type MergeRequest = { iid: number; title: string; url: string; sourceBranch: string; status: string; author: string; createdAt: string; diff: FileDiff[] }
export type Branch = { name: string; url: string; status: string; author: string; createdAt: string; diff: FileDiff[] }
export type OpenProposals = { mergeRequests: MergeRequest[]; branches: Branch[] }
type SavedDraft = { origin: { kind: string; id: number } }

function savedDraft(): SavedDraft | null {
  try {
    const value = sessionStorage.getItem('open-brain-proposal-draft')
    return value ? JSON.parse(value) as SavedDraft : null
  } catch { return null }
}

export default function ProposalsPage() {
  const query = useQuery({ queryKey: ['proposals'], queryFn: () => api<OpenProposals>('/api/proposals'), refetchInterval: 60_000 })
  const draft = savedDraft()

  const mergeRequests = query.data?.mergeRequests ?? []
  const branches = query.data?.branches ?? []
  const hasMergeRequests = mergeRequests.length > 0
  const hasBranches = branches.length > 0
  const isEmpty = query.data && !hasMergeRequests && !hasBranches

  return <section className="page proposals-page">
    <p className="eyebrow">VAULT-WORKFLOW</p>
    <h1>Vorschläge</h1>
    <p className="page-lead">Offene Vault-Vorschläge werden regelmäßig aktualisiert. Änderungen werden erst nach deiner ausdrücklichen Übermittlung an GitLab gesendet.</p>
    {draft && <p className="saved-draft"><Link to={`/proposals/new?kind=${encodeURIComponent(draft.origin.kind)}&id=${draft.origin.id}`}>Gespeicherten Entwurf fortsetzen</Link></p>}
    {query.isPending && <p role="status">Vorschläge werden geladen …</p>}
    {query.isError && <p role="alert">Vorschläge sind gerade nicht verfügbar. Prüfe deine GitLab-Verbindung und lade die Seite erneut.</p>}
    {isEmpty && <p>Es gibt derzeit keine offenen Vorschläge.</p>}
    {hasMergeRequests && <>
      <h2>Offene Merge Requests</h2>
      <ul className="proposal-list" aria-label="Offene Merge Requests">
        {mergeRequests.map((mr) => <li key={mr.iid}>
          <a href={mr.url} target="_blank" rel="noreferrer">{mr.title}</a>
          <span className="proposal-branch">{mr.sourceBranch}</span>
          <span className="proposal-author">{mr.author}</span>
          <span className="proposal-status">{mr.status}</span>
          <time dateTime={mr.createdAt}>{new Date(mr.createdAt).toLocaleDateString('de-DE')}</time>
        </li>)}
      </ul>
    </>}
    {hasBranches && <>
      <h2>Vorschlags-Branches ohne Merge Request</h2>
      <ul className="proposal-list" aria-label="Vorschlags-Branches">
        {branches.map((b) => <li key={b.name}>
          <a href={b.url} target="_blank" rel="noreferrer">{b.name}</a>
          <span className="proposal-author">{b.author}</span>
          <span className="proposal-status">{b.status}</span>
          <time dateTime={b.createdAt}>{new Date(b.createdAt).toLocaleDateString('de-DE')}</time>
        </li>)}
      </ul>
    </>}
  </section>
}
