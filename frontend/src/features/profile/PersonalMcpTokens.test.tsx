import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { describe, expect, it, vi } from 'vitest'
import PersonalMcpTokens from './PersonalMcpTokens'

describe('PersonalMcpTokens', () => {
  it('creates a token, shows it once, and permits revocation', async () => {
    let tokens: object[] = []
    const fetch = vi.fn(async (_url: string, init?: RequestInit) => {
      if (init?.method === 'POST') {
        tokens = [{ id: 1, name: 'ACTOR', expiresAt: '2030-01-01T00:00:00Z' }]
        return new Response(JSON.stringify({ token: 'local-test-token' }), { status: 201 })
      }
      if (init?.method === 'DELETE') {
        tokens = [{ id: 1, name: 'ACTOR', expiresAt: '2030-01-01T00:00:00Z', revokedAt: '2029-01-01T00:00:00Z' }]
        return new Response(null, { status: 204 })
      }
      return new Response(JSON.stringify(tokens), { status: 200 })
    })
    vi.stubGlobal('fetch', fetch)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><PersonalMcpTokens /></QueryClientProvider>)
    fireEvent.change(screen.getByLabelText('Name des Zugangs'), { target: { value: 'ACTOR' } })
    fireEvent.click(screen.getByRole('button', { name: 'Zugang erstellen' }))
    expect(await screen.findByText('local-test-token')).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: 'Token ausblenden' }))
    expect(screen.queryByText('local-test-token')).not.toBeInTheDocument()
    fireEvent.click(await screen.findByRole('button', { name: 'Zugang widerrufen: ACTOR' }))
    await waitFor(() => expect(screen.getByText(/Widerrufen/)).toBeVisible())
    expect(fetch).toHaveBeenCalledWith('/api/account/mcp-access-tokens/1', expect.objectContaining({ method: 'DELETE' }))
  })

  it('reports an invalid token response instead of claiming success', async () => {
    vi.stubGlobal('fetch', vi.fn(async (_url: string, init?: RequestInit) =>
      new Response(JSON.stringify(init?.method === 'POST' ? {} : []), { status: 200 })))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><PersonalMcpTokens /></QueryClientProvider>)
    fireEvent.change(screen.getByLabelText('Name des Zugangs'), { target: { value: 'ACTOR' } })
    fireEvent.click(screen.getByRole('button', { name: 'Zugang erstellen' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Der MCP-Zugang konnte nicht erstellt werden.')
  })
})
