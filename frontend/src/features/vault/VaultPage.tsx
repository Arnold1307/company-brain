import { useQuery } from '@tanstack/react-query'
import { useMemo, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { api, apiPaths } from '../../shared/api/client'
import type { DocumentView, GraphView, UserSource, VaultTree } from '../../shared/api/client'
import { renderMarkdown } from '../../shared/markdown/renderMarkdown'
import FreshnessHint from '../../shared/ui/FreshnessHint'
import KnowledgeMap from './KnowledgeMap'
import type { FindingPage } from '../findings/types'

export default function VaultPage() {
  const [selectedPath, setSelectedPath] = useState('')
  const [searchParams, setSearchParams] = useSearchParams()
  const navigate = useNavigate()
  const sources = useQuery({ queryKey: ['sources'], queryFn: () => api<{ items: UserSource[] }>(apiPaths.sources) })
  const tree = useQuery({ queryKey: ['vault-tree'], queryFn: () => api<VaultTree>(apiPaths.vaultTree) })
  const graph = useQuery({ queryKey: ['vault-graph'], queryFn: () => api<GraphView>(apiPaths.vaultGraph) })
  const findings = useQuery({ queryKey: ['findings', 'vault-map'], queryFn: () => api<FindingPage>('/api/findings?status=OFFEN&size=100') })
  const vault = sources.data?.items.find((source) => source.kind === 'VAULT')
  const path = selectedPath || searchParams.get('path') || tree.data?.notes[0]?.path || ''
  const selectPath = (nextPath: string) => { setSelectedPath(nextPath); setSearchParams({ path: nextPath }) }
  const docQuery = useQuery({
    queryKey: ['document', vault?.id, path, 'main'],
    queryFn: () => api<DocumentView>(`${apiPaths.documents}?source=${vault?.id}&path=${encodeURIComponent(path)}&ref=main`),
    enabled: !!vault && !!path,
  })
  const resolver = useMemo(() => (target: string) => {
    const resolved = docQuery.data?.links.find((link) => link.target === target || link.alias === target)?.targetPath
      ?? tree.data?.notes.find((note) => note.path.replace(/\.md$/i, '').toLocaleLowerCase() === target.replace(/\.md$/i, '').toLocaleLowerCase())?.path
    return resolved ? `/vault?path=${encodeURIComponent(resolved)}` : null
  }, [docQuery.data?.links, tree.data?.notes])

  if (sources.isPending || tree.isPending) return <p role="status">Wissensraum wird geladen …</p>
  if (sources.isError || tree.isError) return <section><h1>Wissensraum</h1><p role="alert">Der Wissensraum ist gerade nicht verfügbar.</p></section>
  return <section className="vault-page">
    <p className="eyebrow">COMPANY VAULT</p><h1>Wissensraum</h1><p className="page-lead">Verbundenes Wissen und seine Verknüpfungen.</p>
    <div className="vault-layout">
      <nav className="vault-tree" aria-label="Notizen">
        <h2>Notizen</h2>
        {tree.data.notes.length === 0 ? <p>Noch keine Notizen vorhanden.</p> : tree.data.notes.map((note) => <button className={path === note.path ? 'tree-item selected' : 'tree-item'} key={note.path} type="button" onClick={() => selectPath(note.path)}>{note.title}</button>)}
      </nav>
      <div className="vault-document">
        {docQuery.isPending && path && <p role="status">Dokument wird geladen …</p>}
        {docQuery.isError && <p role="alert">Dieses Dokument ist gerade nicht verfügbar.</p>}
        {docQuery.data && <article>
          <h2>{docQuery.data.title}</h2><FreshnessHint {...docQuery.data.freshness} />
          {docQuery.data.sections.map((section) => <section key={section.anchor} id={section.anchor}>
            {section.headingPath.length > 0 && <h3>{section.headingPath.at(-1)}</h3>}
            {renderMarkdown(section.text, resolver)}
          </section>)}
        </article>}
      </div>
    </div>
    {graph.data && <section className="map-section"><h2>Wissenskarte</h2><KnowledgeMap nodes={graph.data.nodes} edges={graph.data.edges} findingNodeIds={(findings.data?.items ?? []).flatMap((finding) => finding.evidence.flatMap((item) => 'path' in item ? [`note:${item.path}`] : item.paths.map((path) => `note:${path}`)))} onSelect={(target) => {
      const found = tree.data.notes.find((note) => note.path === target || note.path.replace(/\.md$/i, '') === target)
      if (found) { selectPath(found.path); return }
      const graphNode = graph.data.nodes.find((node) => node.id === `project:${target}`)
      const project = sources.data.items.find((source) => source.kind === 'PROJECT' && (source.name === graphNode?.label || source.name.toLocaleLowerCase() === target.toLocaleLowerCase()))
      if (project) navigate(`/projects/${project.id}`)
    }} /></section>}
  </section>
}
