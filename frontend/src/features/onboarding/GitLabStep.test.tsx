import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import GitLabStep from './GitLabStep'

describe('GitLabStep', () => {
  it('clears the PAT after validation and never renders it', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ state: 'CONNECTED', canPropose: true }), { status: 200 })))
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={queryClient}><MemoryRouter><GitLabStep baseUrl="https://gitlab.example.test" onConnected={() => undefined} /></MemoryRouter></QueryClientProvider>)
    const input = screen.getByLabelText(/personal access token/i)
    fireEvent.change(input, { target: { value: 'glpat-secret-value' } })
    fireEvent.click(screen.getByRole('button', { name: /prüfen/i }))
    await waitFor(() => expect(input).toHaveValue(''))
    expect(document.body.innerHTML).not.toContain('glpat-secret-value')
  })
})
