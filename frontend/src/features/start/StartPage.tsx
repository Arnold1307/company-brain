import { useQuery, useQueries } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { api } from '../../shared/api/client'
import type { StreamChange, StreamFinding, StreamProject } from './streamLayout'
import KnowledgeStream from './KnowledgeStream'
import GoLiveRail from '../projects/GoLiveRail'
import { idValue, type FindingPage } from '../findings/types'

type Page<T> = { items: T[] }
type Project = { id: number; name: string; path: string }
type GoLive = { source: number; name: string; liveMergeRequestOpen: boolean; readmeFreshness: number | null }

export default function StartPage() {
  const projectsQuery = useQuery({ queryKey: ['projects'], queryFn: () => api<Project[]>('/api/projects') })
  const changesQuery = useQuery({ queryKey: ['changes', 'recent'], queryFn: () => api<Page<StreamChange>>('/api/changes?size=100') })
  const findingsQuery = useQuery({ queryKey: ['findings', 'open'], queryFn: () => api<FindingPage>('/api/findings?status=OFFEN&size=100') })
  const projects = projectsQuery.data ?? []
  const goLiveQueries = useQueries({ queries: projects.map((project) => ({ queryKey: ['go-live', project.id], queryFn: () => api<GoLive>(`/api/projects/${project.id}/go-live`), enabled: projects.length > 0 })) })
  const enriched: StreamProject[] = projects.map((project, index) => ({
    id: project.id, name: project.name,
    liveMergeRequestOpen: goLiveQueries[index]?.data?.liveMergeRequestOpen ?? false,
    readmeFreshness: goLiveQueries[index]?.data?.readmeFreshness ?? 0,
  }))
  const changes = changesQuery.data?.items ?? []
  const findings: StreamFinding[] = (findingsQuery.data?.items ?? []).flatMap((finding) => {
    const source = finding.sources[0]
    return source === undefined ? [] : [{ id: idValue(finding.id), source: typeof source === 'number' ? source : source.value, type: finding.type, stage: finding.stage, status: finding.status }]
  })
  const priority = enriched.find((project) => project.liveMergeRequestOpen)
  const loading = projectsQuery.isPending || changesQuery.isPending || findingsQuery.isPending
  if (projectsQuery.isError || changesQuery.isError) return <section className="page"><h1>Start</h1><p role="alert">Der Wissensstrom ist gerade nicht verfügbar.</p></section>
  return <section className="page start-page">
    <p className="eyebrow">DEIN ARBEITSRAUM</p>
    <h1>{priority ? `${priority.name} geht bald live` : changes.length ? 'Dein Wissen bewegt sich weiter' : 'Alles ist auf Kurs'}</h1>
    <p className="page-lead">Änderungen und Dokumentation deiner zugänglichen Projekte in den letzten 14 Tagen.</p>
    {loading ? <p role="status">Wissensstrom wird geladen …</p> : changes.length === 0 ? <div className="empty-next-step"><h2>Noch keine Änderungen</h2><p>Öffne ein Projekt, um Dokumentation und Änderungen anzusehen.</p><Link to="/projects">Projekte ansehen</Link></div> : <KnowledgeStream changes={changes} projects={enriched} findings={findings} />}
    <GoLiveRail projects={enriched} />
    <Link className="text-link" to="/changes">Alle Änderungen ansehen</Link><Link className="text-link" to="/findings">Befunde ansehen{findings.length > 0 ? ` (${findings.length})` : ''}</Link>
  </section>
}
