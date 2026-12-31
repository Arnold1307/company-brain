import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import AgentsPage from './AgentsPage'

describe('AgentsPage webhook support', () => {
  it('creates a signed WEBHOOK agent, displays credentials once, and rotates the secret', async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const path = String(input)
      const method = init?.method ?? 'GET'
      if (method === 'GET' && path === '/api/agents') {
        return new Response(JSON.stringify([
          {
            id: 7,
            name: 'Webhook-Agent',
            description: null,
            enabled: true,
            trigger: 'WEBHOOK',
            cronExpression: null,
            steps: [{ type: 'ASK', prompt: 'Prüfe Event', mode: 'FRAGE', sources: [] }],
            maxRuntimeMin: 30,
            webhookPath: '/hooks/agents/tok-abc',
            hasWebhookSecret: true,
          },
        ]), { status: 200 })
      }
      if (method === 'GET' && path === '/api/mcp-tokens') {
        return new Response(JSON.stringify([]), { status: 200 })
      }
      if (method === 'POST' && path === '/api/agents') {
        return new Response(JSON.stringify({
          id: 7,
          webhookPath: '/hooks/agents/tok-abc',
          webhookSecret: 'whsec-once-123',
        }), { status: 201 })
      }
      if (method === 'POST' && path === '/api/agents/7/webhook-secret/rotate') {
        return new Response(JSON.stringify({
          webhookPath: '/hooks/agents/tok-abc',
          webhookSecret: 'whsec-rotated-456',
        }), { status: 200 })
      }
      return new Response('{}', { status: 404 })
    })
    vi.stubGlobal('fetch', fetchMock)

    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><AgentsPage /></QueryClientProvider>)

    expect(await screen.findByText('/hooks/agents/tok-abc')).toBeVisible()

    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Webhook-Agent' } })
    fireEvent.change(screen.getByLabelText('Auslöser'), { target: { value: 'WEBHOOK' } })
    fireEvent.change(screen.getByLabelText('Frage / Aufgabe (Schritt 1)'), { target: { value: 'Prüfe Event' } })
    fireEvent.click(screen.getByRole('button', { name: 'Agent speichern' }))

    expect(await screen.findByText('whsec-once-123')).toBeVisible()
    expect(screen.getByText('X-Agent-Signature-256')).toBeVisible()

    fireEvent.click(screen.getByRole('button', { name: 'Secret rotieren' }))
    expect(await screen.findByText('whsec-rotated-456')).toBeVisible()
    await waitFor(() => {
      expect(fetchMock).toHaveBeenCalledWith(
        '/api/agents/7/webhook-secret/rotate',
        expect.objectContaining({ method: 'POST' }),
      )
    })
  })
})
