export type StreamChange = {
  id: number
  source: number
  text: string
  occurredAt: string
  stage: 'LIVE' | 'NOT_LIVE'
  kind: string
}

export type StreamProject = {
  id: number
  name: string
  liveMergeRequestOpen: boolean
  readmeFreshness: number
}

export type StreamWindow = { from: string; to: string }
export type StreamDot = StreamChange & { x: number; y: number; lane: number; projectName: string }
export type StreamFinding = { id: number; source: number; type: 'WIDERSPRUCH' | 'FACHLICH_FEHLT' | 'TECHNIK_FEHLT' | 'DOKU_NICHT_GEPFLEGT'; stage: string; status: string }
export type StreamArc = { id: number; source: number; target: string; kind: 'contradiction' | 'gap'; dashed: boolean; x1: number; y1: number; x2: number; y2: number }
export type StreamModel = { width: number; height: number; productionX: number; lanes: Array<{ id: number; name: string; y: number }>; dots: StreamDot[]; lines: never[]; arcs: StreamArc[] }

const WIDTH = 1000
const LEFT = 180
const RIGHT = 28
const TOP = 64
const LANE_HEIGHT = 100
const ZONE_MIN = 120
const MARKER_GAP = 16

/**
 * Pure layout. The production marker sits at the position of `now` in the window (kept clear of both edges); live
 * points are laid out chronologically to its left, points that are not live yet to its right.
 */
export function layoutStream(changes: StreamChange[], projects: StreamProject[], window: StreamWindow, now: Date): StreamModel {
  const from = Date.parse(window.from)
  const to = Date.parse(window.to)
  const range = Math.max(1, to - from)
  const left = LEFT
  const right = WIDTH - RIGHT
  const productionX = Math.min(right - ZONE_MIN, Math.max(left + ZONE_MIN, left + ((now.getTime() - from) / range) * (right - left)))
  const lanes = projects.map((project, lane) => ({ id: project.id, name: project.name, y: TOP + lane * LANE_HEIGHT }))
  const laneById = new Map(lanes.map((lane, index) => [lane.id, { ...lane, index }]))
  const visible = changes.filter((change) => {
    const time = Date.parse(change.occurredAt)
    return Number.isFinite(time) && time >= from && time <= to && laneById.has(change.source)
  }).sort((a, b) => Date.parse(a.occurredAt) - Date.parse(b.occurredAt) || a.id - b.id)
  const dots = visible.flatMap((change) => {
    const lane = laneById.get(change.source)
    if (!lane) return []
    const fraction = (Date.parse(change.occurredAt) - from) / range
    const x = change.stage === 'LIVE'
      ? left + fraction * (productionX - MARKER_GAP - left)
      : productionX + MARKER_GAP + fraction * (right - productionX - MARKER_GAP)
    return [{ ...change, x, y: lane.y, lane: lane.index, projectName: lane.name }]
  })
  return { width: WIDTH, height: TOP * 2 + projects.length * LANE_HEIGHT, productionX, lanes, dots, lines: [], arcs: [] }
}

export function layoutFindingArcs(findings: StreamFinding[], projects: StreamProject[]): StreamArc[] {
  const laneBySource = new Map(projects.map((project, lane) => [project.id, TOP + lane * LANE_HEIGHT]))
  return findings.filter((finding) => finding.status !== 'BEHOBEN' && laneBySource.has(finding.source)).map((finding) => {
    const y = laneBySource.get(finding.source) ?? TOP
    return {
      id: finding.id,
      source: finding.source,
      target: `finding:${finding.id}`,
      kind: finding.type === 'WIDERSPRUCH' ? 'contradiction' : 'gap',
      dashed: finding.type !== 'WIDERSPRUCH',
      x1: LEFT - 10,
      y1: y,
      x2: 72,
      y2: 35,
    }
  })
}

export function recentWindow(days = 14, now = new Date()): StreamWindow {
  const to = now.getTime()
  return { from: new Date(to - days * 86400000).toISOString(), to: new Date(to).toISOString() }
}
