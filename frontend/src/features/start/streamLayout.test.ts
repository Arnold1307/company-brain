import { describe, expect, it } from 'vitest'
import { layoutFindingArcs, layoutStream, type StreamChange, type StreamProject } from './streamLayout'

const projects: StreamProject[] = [{ id: 2, name: 'Shop Backend', liveMergeRequestOpen: true, readmeFreshness: 34 }]
const changes: StreamChange[] = [
  { id: 1, source: 2, text: 'API erweitert', occurredAt: '2026-11-01T00:00:00Z', stage: 'NOT_LIVE', kind: 'CHANGED' },
  { id: 2, source: 2, text: 'Fehler behoben', occurredAt: '2026-11-03T00:00:00Z', stage: 'LIVE', kind: 'FIXED' },
]

describe('layoutStream', () => {
  it('places points in chronological order and separates them at the production marker', () => {
    const model = layoutStream(changes, projects, { from: '2026-10-31T00:00:00Z', to: '2026-11-04T00:00:00Z' })
    expect(model.dots[0].x).toBeLessThan(model.dots[1].x)
    expect(model.productionX).toBeGreaterThan(model.dots[0].x)
    expect(model.dots[0].stage).toBe('NOT_LIVE')
    expect(model.dots[1].stage).toBe('LIVE')
  })

  it('limits the stream to the requested time window', () => {
    const model = layoutStream(changes, projects, { from: '2026-11-02T00:00:00Z', to: '2026-11-04T00:00:00Z' })
    expect(model.dots.map((dot) => dot.id)).toEqual([2])
  })

  it('draws a solid contradiction arc and a dashed gap arc to the vault', () => {
    const arcs = layoutFindingArcs([
      { id: 7, source: 2, type: 'WIDERSPRUCH', stage: 'NOT_LIVE', status: 'OFFEN' },
      { id: 8, source: 2, type: 'FACHLICH_FEHLT', stage: 'NOT_LIVE', status: 'OFFEN' },
    ], projects)
    expect(arcs[0]).toMatchObject({ kind: 'contradiction', dashed: false, target: 'finding:7' })
    expect(arcs[1]).toMatchObject({ kind: 'gap', dashed: true, target: 'finding:8' })
  })

  it('omits resolved findings from stream arcs', () => {
    expect(layoutFindingArcs([{ id: 9, source: 2, type: 'WIDERSPRUCH', stage: 'LIVE', status: 'BEHOBEN' }], projects)).toEqual([])
  })
})
