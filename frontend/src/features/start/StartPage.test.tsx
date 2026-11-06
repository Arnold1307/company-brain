import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import StartPage from './StartPage'

type Options = { live?: boolean; goLiveFails?: boolean; workStyle?: string; findings?: unknown[] }

// Payloads mirror the real API: ids are plain numbers and ChangePage only has items.
function mount(projects: unknown[], changes: unknown[], options: Options = {}) {
  const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
    if (url === '/api/projects') return json(projects)
    if (url.startsWith('/api/changes')) return json({ items: changes })
    if (url.startsWith('/api/findings')) return json({ items: options.findings ?? [] })
    if (url === '/api/session') return json({ id: 1, name: 'A', email: 'a@x', role: 'USER', gitlab: { state: 'CONNECTED', canPropose: true }, onboarding: { completed: true, step: 5 }, sso: null })
    if (url === '/api/onboarding') return json({ step: 5, completed: true, workStyle: options.workStyle ?? 'BUSINESS', usesObsidian: false, notifyByEmail: false })
    if (options.goLiveFails) return json({ code: 'BOOM' }, 500)
    return json({ source: 2, name: 'Shop Backend', notLive: [], findingCounts: {}, findingOwners: [], liveMergeRequestOpen: options.live ?? false, readmeFreshness: 34 })
  })
  vi.stubGlobal('fetch', fetchMock)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const view = render(<QueryClientProvider client={client}><MemoryRouter><StartPage /></MemoryRouter></QueryClientProvider>)
  return { fetchMock, view }
}

const project = { id: 2, name: 'Shop Backend', path: 'team/shop' }
const change = { id: 1, source: 2, text: 'API erweitert', occurredAt: new Date().toISOString(), stage: 'NOT_LIVE', kind: 'CHANGELOG' }

afterEach(() => vi.unstubAllGlobals())

describe('StartPage', () => {
  it('names the most important project when a go-live is approaching', async () => {
    mount([project], [change], { live: true })
    expect(await screen.findByRole('heading', { name: 'Shop Backend geht bald live', level: 1 })).toBeVisible()
  })

  it('clearly says all is on track without open points once everything has loaded', async () => {
    mount([], [])
    expect(await screen.findByRole('heading', { name: 'Alles ist auf Kurs', level: 1 })).toBeVisible()
  })

  it('makes no all-clear claim while queries are still loading', () => {
    vi.stubGlobal('fetch', vi.fn(() => new Promise<Response>(() => undefined)))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><MemoryRouter><StartPage /></MemoryRouter></QueryClientProvider>)
    expect(screen.queryByText('Alles ist auf Kurs')).not.toBeInTheDocument()
  })

  it('shows an error and no all-clear when the go-live query fails', async () => {
    mount([project], [], { goLiveFails: true })
    expect(await screen.findByRole('alert')).toHaveTextContent(/Go-live/)
    expect(screen.queryByText('Alles ist auf Kurs')).not.toBeInTheDocument()
  })

  it('requests documentation findings and only parameters the backend knows', async () => {
    const { fetchMock } = mount([project], [change])
    await screen.findByRole('heading', { level: 1 })
    await waitFor(() => expect(fetchMock.mock.calls.some(([url]) => String(url).startsWith('/api/findings'))).toBe(true))
    expect(fetchMock.mock.calls.some(([url]) => String(url).includes('/api/changes?size'))).toBe(false)
  })

  it.each([['DEVELOPMENT', true], ['BUSINESS', false]])('orders the page for work style %s while keeping the same content', async (workStyle, streamFirst) => {
    mount([project], [change], { workStyle })
    const stream = await screen.findByRole('region', { name: /Wissensstrom/ })
    await waitFor(() => expect(screen.getByRole('complementary', { name: 'Nächster Go-live' })).toBeVisible())
    const rail = screen.getByRole('complementary', { name: 'Nächster Go-live' })
    expect(Boolean(stream.compareDocumentPosition(rail) & Node.DOCUMENT_POSITION_FOLLOWING)).toBe(streamFirst)
    expect(screen.getByRole('link', { name: 'Alle Änderungen ansehen' })).toBeVisible()
  })
})
