import { Link } from 'react-router-dom'
import { layoutFindingArcs, layoutStream, recentWindow, type StreamChange, type StreamFinding, type StreamProject } from './streamLayout'

export default function KnowledgeStream({ changes, projects, findings = [] }: { changes: StreamChange[]; projects: StreamProject[]; findings?: StreamFinding[] }) {
  const model = layoutStream(changes, projects, recentWindow(14))
  const arcs = layoutFindingArcs(findings, projects)
  return <div className="knowledge-stream-scroll" aria-label="Wissensstrom der letzten 14 Tage" tabIndex={0}>
    <svg className="knowledge-stream" viewBox={`0 0 ${model.width} ${model.height}`} role="img" aria-label="Änderungen nach Projekt und Live-Status">
      <line x1={model.productionX} x2={model.productionX} y1="24" y2={model.height - 24} className="production-line" />
      <text x={model.productionX} y="20" textAnchor="middle" className="production-label">PROD</text>
      <circle cx="72" cy="35" r="16" className="finding-vault-ring" aria-label="Vault-Befunde" />
      {arcs.map((arc) => <Link key={arc.id} to={`/findings/${arc.id}`} aria-label={`${arc.kind === 'contradiction' ? 'Widerspruch' : 'Lücke'} zum Vault`}>
        <path d={`M ${arc.x1} ${arc.y1} Q ${(arc.x1 + arc.x2) / 2} ${Math.min(arc.y1, arc.y2) - 20} ${arc.x2} ${arc.y2}`} className={`finding-arc ${arc.kind}`} strokeDasharray={arc.dashed ? '5 5' : undefined} />
      </Link>)}
      {model.lanes.map((lane) => <g key={lane.id}><line x1="160" x2="972" y1={lane.y} y2={lane.y} className="stream-lane" /><text x="12" y={lane.y + 4} className="stream-lane-label">{lane.name}</text></g>)}
      {model.dots.map((dot) => <Link key={dot.id} to={`/projects/${dot.source}?tab=changes&change=${dot.id}`} aria-label={`${dot.text}, ${dot.projectName}, ${dot.stage === 'LIVE' ? 'live' : 'noch nicht live'}`}>
        <circle cx={dot.x} cy={dot.y} r="9" className={`stream-dot ${dot.stage === 'LIVE' ? 'live' : 'not-live'}`} />
        <title>{dot.text}</title>
      </Link>)}
    </svg>
    {model.dots.length > 0 && <div className="stream-details">{model.dots.map((dot) => <Link key={dot.id} to={`/projects/${dot.source}?tab=changes&change=${dot.id}`} className="stream-detail">{dot.text}<small>{dot.projectName} · {dot.stage === 'LIVE' ? 'Live' : 'Noch nicht live'}</small></Link>)}</div>}
  </div>
}
