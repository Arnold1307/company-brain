import { useQuery } from '@tanstack/react-query'
import { useParams } from 'react-router-dom'
import { api } from '../../shared/api/client'
import GoLiveRail from './GoLiveRail'
import PlainLanguage from '../changes/PlainLanguage'

type GoLiveView = { source: number; name: string; notLive: Array<{ id: number; text: string; path?: string }>; findingCounts: Record<string, number>; findingOwners: string[]; liveMergeRequestOpen: boolean; readmeFreshness: number | null }

export default function GoLiveTab() {
  const { id } = useParams()
  const query = useQuery({ queryKey: ['go-live', id], queryFn: () => api<GoLiveView>(`/api/projects/${id}/go-live`), enabled: !!id })
  if (query.isPending) return <p role="status">Go-live-Status wird geladen …</p>
  if (query.isError || !query.data) return <p role="alert">Go-live-Status ist nicht verfügbar.</p>
  return <section className="go-live-tab">
    {query.data.liveMergeRequestOpen && <p className="go-live-hint" role="status">Go-live steht bevor</p>}
    <h2>{query.data.name}</h2>
    <GoLiveRail projects={[{ id: query.data.source, name: query.data.name, liveMergeRequestOpen: query.data.liveMergeRequestOpen, readmeFreshness: query.data.readmeFreshness ?? 0 }]} />
    <h3>Noch nicht live</h3>
    <h3>Verantwortliche für Befunde</h3>
    {query.data.findingOwners.length ? <p>{query.data.findingOwners.join(', ')}</p> : <p>Für die sichtbaren Befunde sind keine Verantwortlichen hinterlegt.</p>}
    {query.data.notLive.length ? <ul>{query.data.notLive.map((change) => <li key={change.id}><p>{change.text}</p><PlainLanguage changeId={change.id} original={change.text} /></li>)}</ul> : <p>Keine offenen Änderungen.</p>}
    <p>{query.data.readmeFreshness == null ? 'Aktualität der README nicht verfügbar.' : `README zuletzt vor ${query.data.readmeFreshness} Commits geändert.`}</p>
  </section>
}
