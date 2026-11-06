import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import FindingDetail from './FindingDetail'

const { apiMock } = vi.hoisted(() => ({ apiMock: vi.fn() }))
vi.mock('../../shared/api/client', () => ({ api: apiMock }))

const finding = {
  id: 5, type: 'WIDERSPRUCH', sources: [1, 2], origin: 'NEU', status: 'OFFEN', stage: 'NOT_LIVE',
  title: 'Rückgabefrist widersprüchlich', text: 'Die Angaben zur Frist unterscheiden sich.',
  evidence: [
    { type: 'Quote', source: 2, path: 'README.md', ref: 'DEVELOP', commit: 'abc', text: 'Retouren sind innerhalb von 14 Tagen möglich.' },
    { type: 'Quote', source: 1, path: 'Retouren.md', ref: 'MAIN', commit: 'def', text: 'Rückgaben sind innerhalb von 30 Tagen möglich.' },
  ],
  history: [], createdAt: '2026-11-06T10:00:00Z', owners: ['mweber'],
}

function renderDetail() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/findings/5']}><Routes><Route path="/findings/:id" element={<FindingDetail />} /></Routes></MemoryRouter></QueryClientProvider>)
}

describe('FindingDetail', () => {
  beforeEach(() => { apiMock.mockReset(); apiMock.mockResolvedValue({ items: [finding] }) })

  it('shows both evidence quotes side by side', async () => {
    renderDetail()
    expect(await screen.findByText(/Retouren sind innerhalb von 14 Tagen möglich/)).toBeVisible()
    expect(screen.getByText(/Rückgaben sind innerhalb von 30 Tagen möglich/)).toBeVisible()
  })

  it('offers a note draft only when the session can propose', async () => {
    apiMock.mockImplementation((path: string) => path === '/api/session'
      ? Promise.resolve({ gitlab: { canPropose: true } })
      : Promise.resolve({ items: [finding] }))
    renderDetail()
    expect(await screen.findByRole('link', { name: 'Notizentwurf aus Befund erstellen' })).toHaveAttribute('href', '/proposals/new?kind=FINDING&id=5')
  })

  it('shows searched areas and makes clear when a gap was not found', async () => {
    apiMock.mockResolvedValue({ items: [{ ...finding, type: 'FACHLICH_FEHLT', evidence: [
      { type: 'Quote', source: 2, path: 'README.md', ref: 'DEVELOP', commit: 'abc', text: 'Shop handles returns.' },
      { type: 'SearchedArea', source: 1, paths: ['fachlich/**', 'Retouren.md'], rejectedCandidates: [] },
    ] }] })
    renderDetail()
    expect(await screen.findByText('Im Vault nicht gefunden')).toBeVisible()
    expect(screen.getByText('fachlich/**')).toBeVisible()
  })

  it('requires a reason before accepting and shows a live-open notice', async () => {
    apiMock.mockResolvedValue({ items: [{ ...finding, stage: 'LIVE' }] })
    renderDetail()
    await screen.findByRole('heading', { name: finding.title })
    fireEvent.click(screen.getByRole('button', { name: /Akzeptieren/i }))
    fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: /Akzeptieren/i }))
    expect(apiMock.mock.calls.some((call) => call[1]?.method === 'PATCH')).toBe(false)
    expect(screen.getByRole('alert')).toHaveTextContent(/Begründung/)
    expect(screen.getByText('Live gegangen mit offenem Befund')).toBeVisible()
  })

})
