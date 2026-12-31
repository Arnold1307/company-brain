import { useQuery } from '@tanstack/react-query'
import { Link } from 'react-router-dom'
import { api, apiPaths } from '../../shared/api/client'
import type { UserSource } from '../../shared/api/client'

export default function ProjectList() {
  const query = useQuery({ queryKey: ['sources'], queryFn: () => api<{ items: UserSource[] }>(apiPaths.sources) })
  if (query.isPending) return <p role="status">Projekte werden geladen …</p>
  if (query.isError) return <p role="alert">Projekte sind gerade nicht verfügbar.</p>
  const projects = query.data.items.filter((source) => source.kind === 'PROJECT')
  return <section className="project-list"><p className="eyebrow">ARBEITSBEREICH</p><h1>Projekte</h1>
    {projects.length === 0 ? <p>Dir sind noch keine Projekte zugewiesen.</p> : projects.map((project) => <Link className="project-card" key={project.id} to={`/projects/${project.id}`}><h2>{project.name}</h2><span>Dokumentation ansehen →</span></Link>)}
  </section>
}
