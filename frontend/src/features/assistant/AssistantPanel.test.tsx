import { fireEvent, render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import AssistantPanel from './AssistantPanel'

const state = vi.hoisted(() => ({ text: '', error: '', citations: [] as Array<{ source: number; path: string; commit: string; notLive: boolean }>, send: vi.fn() }))
vi.mock('./useChatStream', () => ({ useChatStream: () => ({ text: state.text, error: state.error, loading: false, steps: [], citations: state.citations, send: state.send, abort: vi.fn(), chatId: 1 }) }))
vi.mock('./usePageContext', () => ({ usePageContext: () => ({ kind: 'FINDING', id: '5', label: 'Befund Retourenfrist' }) }))

describe('AssistantPanel', () => {
  function renderPanel(canPropose = false) {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(<QueryClientProvider client={queryClient}><MemoryRouter><AssistantPanel canPropose={canPropose} /></MemoryRouter></QueryClientProvider>)
  }

  it('shows the current page context and safely renders model output', () => {
    state.text = '<img src=x onerror=alert(1)>'
    state.error = ''
    state.citations = [{ source: 12, path: 'CHANGELOG.md', commit: 'abcdef12345', notLive: true }]
    renderPanel()
    expect(screen.getByText(/Sieht gerade:/)).toHaveTextContent('Sieht gerade: Befund Retourenfrist 5')
    expect(screen.getByRole('link', { name: /CHANGELOG.md/ })).toBeVisible()
    expect(screen.getByText('noch nicht live')).toBeVisible()
    expect(document.querySelector('img')).toBeNull()
  })

  it('keeps the user prompt as text and retains it after an AI error', () => {
    state.text = ''
    state.citations = []
    state.error = 'KI nicht erreichbar. Bitte spÃ¤ter erneut versuchen.'
    renderPanel()
    const input = screen.getByRole('textbox', { name: /Frage/i })
    fireEvent.change(input, { target: { value: '<img src=x onerror=alert(1)>' } })
    expect(document.querySelector('img')).toBeNull()
    expect(input).toHaveValue('<img src=x onerror=alert(1)>')
    expect(screen.getByRole('alert')).toHaveTextContent(/KI nicht erreichbar/)
  })

  it('offers a note draft only when the user can propose', () => {
    state.text = 'Eine Antwort'
    state.citations = []
    state.error = ''
    const { unmount } = renderPanel(false)
    expect(screen.queryByRole('link', { name: 'Notizentwurf aus Antwort erstellen' })).not.toBeInTheDocument()
    unmount()
    renderPanel(true)
    expect(screen.getByRole('link', { name: 'Notizentwurf aus Antwort erstellen' })).toHaveAttribute('href', '/proposals/new?kind=CHAT&id=1')
  })
})
