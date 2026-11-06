import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import StartPage from './StartPage'

function mount(projects: unknown[], changes: unknown[], live = false) {
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    const body = url === '/api/projects' ? projects : url.startsWith('/api/changes') ? { items: changes, page: 0, size: 100, total: changes.length }
      : { source: 2, name: 'Shop Backend', notLive: [], findingCounts: {}, liveMergeRequestOpen: live, readmeFreshness: 34 }
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }))
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(<QueryClientProvider client={client}><MemoryRouter><StartPage /></MemoryRouter></QueryClientProvider>)
}

describe('StartPage', () => {
  it('names the most important project when a go-live is approaching', async () => {
    mount([{ id: 2, name: 'Shop Backend', path: 'team/shop' }], [{ id: 1, source: 2, text: 'API erweitert', occurredAt: new Date().toISOString(), stage: 'NOT_LIVE', kind: 'CHANGED' }], true)
    expect(await screen.findByRole('heading', { name: 'Shop Backend geht bald live', level: 1 })).toBeVisible()
  })

  it('clearly says all is on track without open points', async () => {
    mount([], [])
    expect(await screen.findByRole('heading', { name: 'Alles ist auf Kurs', level: 1 })).toBeVisible()
  })
})
