import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import ContextPage from './ContextPage'

describe('ContextPage upload search and chunk count', () => {
  it('renders upload chunk count and searches uploaded documents', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const path = String(input)
      if (path === '/api/context/circles') {
        return new Response(JSON.stringify([]), { status: 200 })
      }
      if (path === '/api/context/uploads') {
        return new Response(JSON.stringify([
          {
            id: 3,
            filename: 'handbuch.pdf',
            contentType: 'application/pdf',
            sizeBytes: 2048,
            chunkCount: 4,
            createdAt: '2026-12-01T10:00:00Z',
          },
        ]), { status: 200 })
      }
      if (path === '/api/context/uploads/search?q=Freigabe') {
        return new Response(JSON.stringify([
          {
            uploadId: 3,
            filename: 'handbuch.pdf',
            contentType: 'application/pdf',
            snippet: '... Freigabe über Prüfstand ...',
            rank: 0.75,
          },
        ]), { status: 200 })
      }
      return new Response('[]', { status: 200 })
    })
    vi.stubGlobal('fetch', fetchMock)

    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><ContextPage /></QueryClientProvider>)

    expect(await screen.findByText(/4 Abschnitte/)).toBeVisible()

    fireEvent.change(screen.getByLabelText('Uploads durchsuchen'), { target: { value: 'Freigabe' } })
    fireEvent.click(screen.getByRole('button', { name: 'Suchen' }))

    expect(await screen.findByText(/Freigabe über Prüfstand/)).toBeVisible()
    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/context/uploads/search?q=Freigabe',
        expect.anything(),
      )
    })
  })
})
