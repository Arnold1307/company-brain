import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { api } from '../../shared/api/client'

type Proposal = { iid: number; title: string; url: string; sourceBranch: string; createdAt: string }
type SavedDraft = { origin: { kind: string; id: number } }

function savedDraft(): SavedDraft | null {
  try {
    const value = sessionStorage.getItem('open-brain-proposal-draft')
    return value ? JSON.parse(value) as SavedDraft : null
  } catch { return null }
}

export default function ProposalsPage() {
  const query = useQuery({ queryKey: ['proposals'], queryFn: () => api<Proposal[]>('/api/proposals'), refetchInterval: 60_000 })
  const draft = savedDraft()

  return <section className="page proposals-page">
    <p className="eyebrow">VAULT-WORKFLOW</p>
    <h1>Vorschläge</h1>
    <p className="page-lead">Offene Vault-Vorschläge werden regelmäßig aktualisiert. Änderungen werden erst nach deiner ausdrücklichen Übermittlung an GitLab gesendet.</p>
    {draft && <p className="saved-draft"><Link to={`/proposals/new?kind=${encodeURIComponent(draft.origin.kind)}&id=${draft.origin.id}`}>Gespeicherten Entwurf fortsetzen</Link></p>}
    {query.isPending && <p role="status">Vorschläge werden geladen …</p>}
    {query.isError && <p role="alert">Vorschläge sind gerade nicht verfügbar. Prüfe deine GitLab-Verbindung und lade die Seite erneut.</p>}
    {query.data && query.data.length === 0 && <p>Es gibt derzeit keine offenen Vorschläge.</p>}
    {query.data && query.data.length > 0 && <ul className="proposal-list">{query.data.map((proposal) => <li key={proposal.iid}>
      <a href={proposal.url} target="_blank" rel="noreferrer">{proposal.title}</a>
      <span>{proposal.sourceBranch}</span>
      <time dateTime={proposal.createdAt}>{new Date(proposal.createdAt).toLocaleDateString('de-DE')}</time>
    </li>)}</ul>}
  </section>
}
