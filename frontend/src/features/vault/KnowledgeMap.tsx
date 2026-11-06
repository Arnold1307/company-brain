import { forceCenter, forceLink, forceManyBody, forceSimulation } from 'd3-force'
import { useMemo } from 'react'

export type MapNode = { id: string; kind: 'NOTE' | 'PROJECT'; label: string }
export type MapEdge = { from: string; to: string }

type Props = { nodes: MapNode[]; edges: MapEdge[]; onSelect: (path: string) => void; findingNodeIds?: string[] }
type PositionedNode = MapNode & { x: number; y: number }

export default function KnowledgeMap({ nodes, edges, onSelect, findingNodeIds = [] }: Props) {
  const positioned = useMemo(() => {
    const width = 640
    const height = 420
    const simNodes = nodes.map((node, index) => ({ ...node, x: width / 2 + Math.cos(index) * 90, y: height / 2 + Math.sin(index) * 90 }))
    const simEdges = edges.map((edge) => ({ source: edge.from, target: edge.to }))
    const layout = forceSimulation(simNodes).force('link', forceLink(simEdges).id((node) => (node as PositionedNode).id).distance(90))
      .force('charge', forceManyBody().strength(-180)).force('center', forceCenter(width / 2, height / 2)).stop()
    for (let tick = 0; tick < 120; tick++) layout.tick()
    return { nodes: simNodes, width, height }
  }, [edges, nodes])

  const byId = new Map(positioned.nodes.map((node) => [node.id, node]))
  return <div className="knowledge-map-wrap"><svg className="knowledge-map" viewBox={`0 0 ${positioned.width} ${positioned.height}`} role="img" aria-label="Wissenskarte">
    {edges.map((edge) => {
      const from = byId.get(edge.from); const to = byId.get(edge.to)
      return from && to ? <line key={`${edge.from}-${edge.to}`} x1={from.x} y1={from.y} x2={to.x} y2={to.y} className="map-edge" aria-hidden="true" /> : null
    })}
    {positioned.nodes.map((node) => <g key={node.id} role="button" tabIndex={0} aria-label={node.label} className={`map-node ${node.kind.toLowerCase()}`}
      transform={`translate(${node.x}, ${node.y})`} onClick={() => onSelect(node.id.replace(/^(note|project):/, ''))}
      onKeyDown={(event) => { if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); onSelect(node.id.replace(/^(note|project):/, '')) } }}>
      {findingNodeIds.includes(node.id) && <circle r="32" className="map-finding-ring" aria-label="Offener Befund" />}
      <circle r="25" /><text textAnchor="middle" y="45">{node.label}</text>
    </g>)}
  </svg></div>
}
