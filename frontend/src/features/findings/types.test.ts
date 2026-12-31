import { describe, expect, it } from 'vitest'
import { vaultNoteNodeIds, type Finding } from './types'

const base: Pick<Finding, 'origin' | 'status' | 'stage' | 'title' | 'text' | 'sources' | 'history' | 'createdAt' | 'owners'> = {
  origin: 'NEU', status: 'OFFEN', stage: 'NOT_LIVE', title: 'Titel', text: 'Text', sources: [1, 2],
  history: [], createdAt: '2026-11-06T10:00:00Z', owners: [],
}

describe('vaultNoteNodeIds', () => {
  it('maps only quotes from the vault source to note nodes', () => {
    const findings: Finding[] = [{
      ...base, id: 1, type: 'WIDERSPRUCH',
      evidence: [
        { type: 'Quote', source: 1, path: 'Retouren.md', ref: 'MAIN', commit: 'abc', text: 'Vault' },
        { type: 'Quote', source: 2, path: 'README.md', ref: 'DEVELOP', commit: 'def', text: 'Projekt' },
      ],
    }]
    expect(vaultNoteNodeIds(findings, 1)).toEqual(['note:Retouren.md'])
  })

  it('does not map searched areas, which describe what was not found', () => {
    const findings: Finding[] = [{
      ...base, id: { value: 2 }, type: 'FACHLICH_FEHLT',
      evidence: [{ type: 'SearchedArea', source: { value: 1 }, paths: ['fachlich/**', 'Retouren.md'], rejectedCandidates: [] }],
    }]
    expect(vaultNoteNodeIds(findings, 1)).toEqual([])
  })

  it('maps nothing while the vault source is unknown', () => {
    const findings: Finding[] = [{
      ...base, id: 3, type: 'WIDERSPRUCH',
      evidence: [{ type: 'Quote', source: 1, path: 'Retouren.md', ref: 'MAIN', commit: 'abc', text: 'Vault' }],
    }]
    expect(vaultNoteNodeIds(findings, undefined)).toEqual([])
  })
})
