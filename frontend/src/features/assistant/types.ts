export type PageContext = {
  kind: 'START' | 'CHANGES' | 'PROJECT' | 'FINDING' | 'DOCUMENT' | 'PROPOSAL'
  id?: string
  source?: number
  path?: string
  label: string
}

export type ChatMode = 'FRAGE' | 'FEHLER' | 'IDEEN'
export type ChatCitation = { id?: string; source?: number | { value: number }; path: string; anchor?: string; ref?: string; commit?: string; notLive?: boolean }
