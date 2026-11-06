import { fireEvent, render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import ProfilePage from './ProfilePage'

describe('ProfilePage', () => {
  it('asks before removing the GitLab connection', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ state: 'CONNECTED', username: 'mara', baseUrl: 'https://gitlab.example.test' }), { status: 200 })))
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={queryClient}><MemoryRouter><ProfilePage /></MemoryRouter></QueryClientProvider>)
    fireEvent.click(await screen.findByRole('button', { name: /zugang entfernen/i }))
    expect(screen.getByRole('dialog')).toHaveTextContent(/wirklich entfernen/i)
  })
})
