import { useLocation, useParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { api, apiPaths, type UserSource } from '../../shared/api/client'
import type { PageContext } from './types'

export function usePageContext(): PageContext {
  const location = useLocation()
  const params = useParams()
  const search = new URLSearchParams(location.search)
  const sources = useQuery({ queryKey: ['sources'], queryFn: () => api<{ items: UserSource[] }>(apiPaths.sources), enabled: location.pathname === '/vault' })
  const path = location.pathname
  if (path === '/changes') return { kind: 'CHANGES', label: 'Änderungen' }
  if (path === '/findings') return { kind: 'FINDING', label: 'Befunde' }
  if (path.startsWith('/findings/')) return { kind: 'FINDING', id: params.id ?? path.split('/').at(-1), label: 'Befund' }
  if (path.startsWith('/projects/')) return { kind: 'PROJECT', id: params.id ?? path.split('/')[2], source: Number(params.id ?? path.split('/')[2]), path: search.get('path') ?? undefined, label: 'Projekt' }
  if (path === '/projects') return { kind: 'PROJECT', label: 'Projekte' }
  if (path === '/vault') return { kind: 'DOCUMENT', source: sources.data?.items.find((source) => source.kind === 'VAULT')?.id, path: search.get('path') ?? undefined, label: 'Wissensraum' }
  return { kind: 'START', label: 'Start' }
}
