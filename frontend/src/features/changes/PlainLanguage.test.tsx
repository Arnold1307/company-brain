import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import PlainLanguage from './PlainLanguage'

describe('PlainLanguage', () => {
  it('marks generated language as AI and preserves the original', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ text: 'Das bedeutet: 14 Tage.', generatedByAi: true }), { status: 200 })))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><PlainLanguage changeId={4} original="14-day return period" /></QueryClientProvider>)
    expect(await screen.findByText(/KI-Übersetzung/)).toBeVisible()
    expect(screen.getByText('14-day return period')).toBeVisible()
    expect(screen.getByText('Das bedeutet: 14 Tage.')).toBeVisible()
  })

  it('keeps the original visible when translation fails', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({ code: 'AI_UNAVAILABLE' }), { status: 503 })))
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><PlainLanguage changeId={4} original="14-day return period" /></QueryClientProvider>)
    expect(screen.getByText('14-day return period')).toBeVisible()
    expect(await screen.findByRole('alert')).toHaveTextContent(/Übersetzung/)
  })
})
