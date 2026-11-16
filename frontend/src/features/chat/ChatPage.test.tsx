import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import ChatPage from './ChatPage'
import { calculateContextRing } from './ContextRing'

describe('ContextRing and ChatPage', () => {
  it('calculates Context-Ring token/char budget across circle, uploads, and websearch', () => {
    const budget = calculateContextRing({
      questionChars: 400,
      circleChars: 2000,
      uploadCount: 2,
      webSearch: true,
    })
    // 1600 (system) + 2000 (circle) + 6000 (2 uploads) + 2500 (web) + 400 (question) = 12500
    expect(budget.used).toBe(12_500)
    expect(budget.percent).toBe(31)
  })

  it('loads Kontext-Zirkel and updates the Context-Ring when a circle is selected', async () => {
    const circles = [
      {
        id: 7,
        name: 'Architektur-Zirkel',
        description: 'Regeln',
        visibility: 'private',
        owned: true,
        items: [
          {
            id: 1,
            type: 'prompt',
            name: 'Systemregel',
            active: true,
            requiresAuth: false,
            payload: 'A'.repeat(989), // 11 + 989 = 1000 chars
          },
        ],
      },
    ]
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input)
        if (url.includes('/api/context/circles')) {
          return new Response(JSON.stringify(circles), { status: 200 })
        }
        return new Response(JSON.stringify([]), { status: 200 })
      }),
    )

    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter>
          <ChatPage />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    expect(await screen.findByRole('option', { name: 'Architektur-Zirkel' })).toBeInTheDocument()
    expect(screen.getByTestId('context-ring-usage')).toHaveTextContent('1600 / 40000 Zeichen')

    fireEvent.change(screen.getByLabelText('Kontext-Zirkel auswählen'), { target: { value: '7' } })
    await waitFor(() =>
      expect(screen.getByTestId('context-ring-usage')).toHaveTextContent('2600 / 40000 Zeichen'),
    )
  })
})
