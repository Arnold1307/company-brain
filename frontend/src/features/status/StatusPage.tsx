import { useQuery } from '@tanstack/react-query'
import { api, apiPaths } from '../../shared/api/client'
import type { Status } from '../../shared/api/client'

export default function StatusPage() {
  const query = useQuery({ queryKey: ['status'], queryFn: () => api<Status>(apiPaths.status) })
  if (query.isPending) return <p role="status">Status wird geladen …</p>
  if (query.isError) return <section><h1>Systemstatus</h1><p role="alert">Der Status ist gerade nicht verfügbar.</p><button className="button" onClick={() => void query.refetch()}>Erneut versuchen</button></section>
  return <section className="status-page">
    <p className="eyebrow">ÜBERSICHT</p><h1>Systemstatus</h1><p className="page-lead">Der aktuelle Stand deiner verbundenen Wissensquellen.</p>
    {query.data.notes.map((note, index) => <p className="status-note" key={`${note.area}-${index}`}>{note.message}</p>)}
    {query.data.sources.length === 0 ? <div className="empty-card"><h2>Noch keine Quellen verbunden</h2><p>Verbinde GitLab, um deinen Wissensraum zu füllen.</p></div> : <div className="source-list">{query.data.sources.map((source) => <article className="source-card" key={source.id}>
      <div className="source-heading"><span className="source-dot" aria-hidden="true"/><div><h2>{source.name}</h2><p>{source.kind}</p></div></div>
      {source.refs.map((ref) => <div className="ref-row" key={ref.ref}><b>{ref.ref}</b><span>{ref.error ? <span className="status-error">{ref.error}</span> : ref.activeCommit ? `Aktuell · ${ref.activeCommit.slice(0, 8)}` : 'Noch nicht synchronisiert'}</span></div>)}
    </article>)}</div>}
  </section>
}
