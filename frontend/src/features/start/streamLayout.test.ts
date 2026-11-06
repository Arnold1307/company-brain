import { describe, expect, it, vi } from 'vitest'
import { layoutFindingArcs, layoutStream, type StreamChange, type StreamProject } from './streamLayout'

const NOW = new Date('2026-11-04T00:00:00Z')
const window = { from: '2026-10-31T00:00:00Z', to: '2026-11-04T00:00:00Z' }
const projects: StreamProject[] = [{ id: 2, name: 'Shop Backend', liveMergeRequestOpen: true, readmeFreshness: 34 }]
const changes: StreamChange[] = [
  { id: 1, source: 2, text: 'API erweitert', occurredAt: '2026-11-01T00:00:00Z', stage: 'NOT_LIVE', kind: 'CHANGELOG' },
  { id: 2, source: 2, text: 'Fehler behoben', occurredAt: '2026-11-03T00:00:00Z', stage: 'LIVE', kind: 'CHANGELOG' },
]

describe('layoutStream', () => {
  it('places points of the same stage in chronological order', () => {
    const live: StreamChange[] = [changes[1], { ...changes[1], id: 3, occurredAt: '2026-11-02T00:00:00Z' }]
    const model = layoutStream(live, projects, window, NOW)
    expect(model.dots.map((dot) => dot.id)).toEqual([3, 2])
    expect(model.dots[0].x).toBeLessThan(model.dots[1].x)
  })

  it('puts the production marker between the live and the not-live points', () => {
    const model = layoutStream(changes, projects, window, NOW)
    const live = model.dots.find((dot) => dot.stage === 'LIVE')
    const notLive = model.dots.find((dot) => dot.stage === 'NOT_LIVE')
    expect(live?.x).toBeLessThan(model.productionX)
    expect(model.productionX).toBeLessThan(notLive?.x ?? Number.NEGATIVE_INFINITY)
  })

  it('is pure: the same input gives the same layout whatever the clock says', () => {
    const first = layoutStream(changes, projects, window, NOW)
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2030-01-01T00:00:00Z'))
    const second = layoutStream(changes, projects, window, NOW)
    vi.useRealTimers()
    expect(second).toEqual(first)
  })

  it('limits the stream to the requested time window', () => {
    const model = layoutStream(changes, projects, { from: '2026-11-02T00:00:00Z', to: '2026-11-04T00:00:00Z' }, NOW)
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
