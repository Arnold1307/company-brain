import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api, apiPaths } from '../../shared/api/client'
import type { DocumentView, UserSource } from '../../shared/api/client'
import { renderMarkdown } from '../../shared/markdown/renderMarkdown'
import FreshnessHint from '../../shared/ui/FreshnessHint'

export default function ProjectPage() {
  const { id } = useParams()
  const [ref, setRef] = useState<'live' | 'develop'>('live')
  const sources = useQuery({ queryKey: ['sources'], queryFn: () => api<{ items: UserSource[] }>(apiPaths.sources) })
  const source = sources.data?.items.find((item) => item.kind === 'PROJECT' && item.id === Number(id))
  const document = useQuery({
    queryKey: ['project-readme', source?.id, ref],
    queryFn: () => api<DocumentView>(`${apiPaths.documents}?source=${source?.id}&path=README.md&ref=${ref}`),
    enabled: !!source,
  })
  if (sources.isPending) return <p role="status">Projekt wird geladen …</p>
  if (sources.isError || !source) return <section><h1>Projekt nicht gefunden</h1><Link to="/projects">Zur Projektübersicht</Link></section>
  return <section className="project-page">
    <p className="eyebrow"><Link to="/projects">PROJEKTE</Link> / DOKUMENTATION</p><h1>{source.name}</h1>
    <nav className="project-tabs" aria-label="Projektbereiche"><button type="button" className="active">Dokumentation</button><button type="button" disabled title="Der Go-live-Bereich folgt später">Go-live</button><button type="button" disabled>Changelog</button><button type="button" disabled>Befunde</button></nav>
    <div className="ref-switch" role="group" aria-label="Code-Stand"><button type="button" aria-pressed={ref === 'live'} onClick={() => setRef('live')}>Live</button><button type="button" aria-pressed={ref === 'develop'} onClick={() => setRef('develop')}>Entwicklungsstand</button></div>
    {document.isPending && <p role="status">Dokumentation wird geladen …</p>}
    {document.isError && <p role="alert">README.md ist in diesem Stand nicht verfügbar.</p>}
    {document.data && <article className="project-document"><h2>{document.data.title}</h2><FreshnessHint {...document.data.freshness} />
      {document.data.sections.map((section) => <section id={section.anchor} key={section.anchor}>{section.headingPath.length > 0 && <h3>{section.headingPath.at(-1)}</h3>}{renderMarkdown(section.text, (target) => {
        const match = document.data.links.find((link) => link.target === target || link.alias === target)?.targetPath
        return match ? `/projects/${source.id}?path=${encodeURIComponent(match)}&ref=${ref}` : null
      })}</section>)}
    </article>}
  </section>
}
