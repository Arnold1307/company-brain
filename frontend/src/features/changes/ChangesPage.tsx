import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../../shared/api/client'
import type { StreamChange } from '../start/streamLayout'
import PlainLanguage from './PlainLanguage'

type ChangePage = { items: Array<StreamChange & { path?: string; version?: string | null }> }

export default function ChangesPage() {
  const [notLive, setNotLive] = useState(false)
  const query = useQuery({ queryKey: ['changes', notLive], queryFn: () => api<ChangePage>(notLive ? '/api/changes?stage=NOT_LIVE' : '/api/changes') })
  const projects = useQuery({ queryKey: ['projects'], queryFn: () => api<Array<{ id: number; name: string }>>('/api/projects') })
  const names = new Map((Array.isArray(projects.data) ? projects.data : []).map((project) => [project.id, project.name]))
  if (query.isPending) return <section className="page"><h1>Änderungen</h1><p role="status">Änderungen werden geladen …</p></section>
  if (query.isError || !query.data) return <section className="page"><h1>Änderungen</h1><p role="alert">Änderungen sind nicht verfügbar.</p></section>
  return <section className="page changes-page">
    <p className="eyebrow">WISSENSSTROM</p><h1>Änderungen</h1>
    <button type="button" aria-pressed={notLive} onClick={() => setNotLive((current) => !current)}>Noch nicht live</button>
    {query.data.items.length === 0 ? <div className="empty-next-step"><h2>Noch nichts offen</h2><p>Dokumentation und Änderungen erscheinen hier, sobald sie erfasst wurden.</p><Link to="/projects">Projekt-Dokumentation ansehen</Link></div> : <ul className="change-list">{query.data.items.map((change) => <li key={change.id} id={`change-${change.id}`}><Link to={change.stage === 'LIVE' ? `/projects/${change.source}` : `/projects/${change.source}?tab=go-live`}><b>{names.get(change.source) ?? `Projekt ${change.source}`}</b><span>{change.text}</span><small>{change.stage === 'LIVE' ? 'Live' : 'Noch nicht live'} · {new Date(change.occurredAt).toLocaleDateString('de-DE')}</small></Link><PlainLanguage changeId={change.id} original={change.text} /></li>)}</ul>}
  </section>
}
