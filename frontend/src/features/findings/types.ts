export type FindingEvidence =
  | { type?: 'Quote'; source: number | { value: number }; path: string; ref: string; commit: string; text: string }
  | { type?: 'SearchedArea'; source: number | { value: number }; paths: string[]; rejectedCandidates?: string[] }

export type Finding = {
  id: number | { value: number }
  type: 'WIDERSPRUCH' | 'FACHLICH_FEHLT' | 'TECHNIK_FEHLT' | 'DOKU_NICHT_GEPFLEGT'
  sources: Array<number | { value: number }>
  origin: 'NEU' | 'BESTAND'
  status: 'OFFEN' | 'IN_BEARBEITUNG' | 'BEHOBEN' | 'AKZEPTIERT'
  stage: 'LIVE' | 'NOT_LIVE'
  title: string
  text: string
  evidence: FindingEvidence[]
  history: Array<{ from: string; to: string; reason?: string | null }>
  createdAt: string
  owners: string[]
}

export type FindingPage = { items: Finding[] }

export function idValue(id: number | { value: number }): number {
  return typeof id === 'number' ? id : id.value
}

export function quoteEvidence(evidence: FindingEvidence[]) {
  return evidence.filter((item): item is Extract<FindingEvidence, { path: string }> => 'path' in item)
}

export function searchedAreas(evidence: FindingEvidence[]) {
  return evidence.filter((item): item is Extract<FindingEvidence, { paths: string[] }> => 'paths' in item)
}
