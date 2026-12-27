import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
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

// The detail page loads the finding by id and the session; every other request is a test failure.
function respondWith(current: object, session: object = { gitlab: { canPropose: false } }) {
  apiMock.mockImplementation((path: string) => {
    if (path === '/api/session') return Promise.resolve(session)
    if (path === '/api/findings/5') return Promise.resolve(current)
    return Promise.reject(new Error(`unexpected request ${path}`))
  })
}

function patchBody() {
  const patch = apiMock.mock.calls.find((call) => call[1]?.method === 'PATCH')
  return patch ? JSON.parse(patch[1].body) : undefined
}

function renderDetail() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/findings/5']}><Routes><Route path="/findings/:id" element={<FindingDetail />} /></Routes></MemoryRouter></QueryClientProvider>)
}

describe('FindingDetail', () => {
  beforeEach(() => { apiMock.mockReset(); respondWith(finding) })

  it('shows both evidence quotes side by side', async () => {
    renderDetail()
    expect(await screen.findByText(/Retouren sind innerhalb von 14 Tagen möglich/)).toBeVisible()
    expect(screen.getByText(/Rückgaben sind innerhalb von 30 Tagen möglich/)).toBeVisible()
  })

  it('renders commit identifiers returned as value objects', async () => {
    respondWith({ ...finding, evidence: finding.evidence.map((quote) => ({ ...quote, commit: { value: 'abcdef012345' } })) })
    renderDetail()
    expect(await screen.findAllByText(/abcdef01/)).toHaveLength(2)
  })

  it('fetches the single finding by id instead of searching a list', async () => {
    renderDetail()
    await screen.findByRole('heading', { name: finding.title })
    expect(apiMock).toHaveBeenCalledWith('/api/findings/5')
    expect(apiMock.mock.calls.some((call) => String(call[0]).startsWith('/api/findings?'))).toBe(false)
  })

  it('shows both quotes without a middle claim when the backend gives no difference', async () => {
    renderDetail()
    expect(await screen.findByText(/Retouren sind innerhalb von 14 Tagen möglich/)).toBeVisible()
    expect(screen.queryByText('passt nicht zusammen')).not.toBeInTheDocument()
  })

  it('labels the literal backend difference in the middle of the comparison', async () => {
    respondWith({ ...finding, difference: '"14" <> "30"' })
    renderDetail()
    expect(await screen.findByText('"14" <> "30"')).toBeVisible()
    expect(screen.getByText('Wörtlicher Unterschied:')).toBeVisible()
    expect(screen.queryByText('passt nicht zusammen')).not.toBeInTheDocument()
  })

  it('moves a finding to in progress without accepting it or sending a reason', async () => {
    renderDetail()
    fireEvent.click(await screen.findByRole('button', { name: 'In Bearbeitung' }))
    await waitFor(() => expect(patchBody()).toBeDefined())
    expect(apiMock).toHaveBeenCalledWith('/api/findings/5', expect.objectContaining({ method: 'PATCH' }))
    expect(patchBody()).toEqual({ status: 'IN_BEARBEITUNG' })
  })

  it('sends the typed reason when accepting', async () => {
    renderDetail()
    fireEvent.click(await screen.findByRole('button', { name: 'Akzeptieren' }))
    fireEvent.change(screen.getByLabelText('Begründung'), { target: { value: ' Gilt für Altbestellungen ' } })
    fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: 'Akzeptieren' }))
    await waitFor(() => expect(patchBody()).toBeDefined())
    expect(patchBody()).toEqual({ status: 'AKZEPTIERT', reason: 'Gilt für Altbestellungen' })
  })

  it('offers a note draft only when the session can propose', async () => {
    respondWith(finding, { gitlab: { canPropose: true } })
    renderDetail()
    expect(await screen.findByRole('link', { name: 'Notizentwurf aus Befund erstellen' })).toHaveAttribute('href', '/proposals/new?kind=FINDING&id=5')
  })

  it('explains that a finding could not be checked yet and stays open', async () => {
    respondWith({ ...finding, checkState: 'NICHT_PRUEFBAR' })
    renderDetail()
    expect(await screen.findByText(/Nicht prüfbar: Die Quelle dieses Befunds ist im Vault nicht durchsuchbar/)).toBeVisible()
  })

  it('shows no check notice for a finding that was checked', async () => {
    respondWith({ ...finding, checkState: 'GEPRUEFT' })
    renderDetail()
    await screen.findByRole('heading', { name: finding.title })
    expect(screen.queryByText(/Nicht prüfbar/)).toBeNull()
  })

  it('shows searched areas and makes clear when a gap was not found', async () => {
    respondWith({ ...finding, type: 'FACHLICH_FEHLT', evidence: [
      { type: 'Quote', source: 2, path: 'README.md', ref: 'DEVELOP', commit: 'abc', text: 'Shop handles returns.' },
      { type: 'SearchedArea', source: 1, paths: ['fachlich/**', 'Retouren.md'], rejectedCandidates: [] },
    ] })
    renderDetail()
    expect(await screen.findByText('Im Vault nicht gefunden')).toBeVisible()
    expect(screen.getByText('fachlich/**')).toBeVisible()
    expect(screen.getByText('„Shop handles returns.“')).toBeVisible()
    expect(screen.queryByText('Passt nicht zusammen')).not.toBeInTheDocument()
  })

  it('requires a reason before accepting and shows a live-open notice', async () => {
    respondWith({ ...finding, stage: 'LIVE' })
    renderDetail()
    await screen.findByRole('heading', { name: finding.title })
    fireEvent.click(screen.getByRole('button', { name: /Akzeptieren/i }))
    fireEvent.click(within(screen.getByRole('dialog')).getByRole('button', { name: /Akzeptieren/i }))
    expect(apiMock.mock.calls.some((call) => call[1]?.method === 'PATCH')).toBe(false)
    expect(screen.getByRole('alert')).toHaveTextContent(/Begründung/)
    expect(screen.getByText('Live gegangen mit offenem Befund')).toBeVisible()
  })
})
