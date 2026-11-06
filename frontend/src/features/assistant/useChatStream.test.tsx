import { act, renderHook, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { useChatStream } from './useChatStream'

function eventStream(events: Array<[string, string]>) {
  const body = events.map(([name, data]) => `event: ${name}\ndata: ${data}\n\n`).join('')
  return new Response(new ReadableStream({
    start(controller) { controller.enqueue(new TextEncoder().encode(body)); controller.close() },
  }), { status: 200, headers: { 'Content-Type': 'text/event-stream' } })
}

describe('useChatStream', () => {
  it('creates a chat, streams steps/citations and sends the selected mode and page', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 42 }), { status: 200 }))
      .mockResolvedValueOnce(eventStream([['step', 'Quellen werden geprÃ¼ft'], ['delta', 'Antwort [1]'], ['citation', JSON.stringify({ path: 'CHANGELOG.md', commit: 'abc', notLive: true })], ['done', '{}']]))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useChatStream())

    await act(async () => { await result.current.send('Frage', 'IDEEN', { kind: 'FINDING', id: '5', label: 'Befund' }) })

    expect(result.current.steps).toContain('Quellen werden geprÃ¼ft')
    expect(result.current.text).toBe('Antwort [1]')
    expect(result.current.citations[0]?.notLive).toBe(true)
    expect(fetchMock.mock.calls[1]?.[1]).toMatchObject({ method: 'POST' })
    expect(JSON.parse(String(fetchMock.mock.calls[1]?.[1] && (fetchMock.mock.calls[1]?.[1] as RequestInit).body))).toMatchObject({ mode: 'IDEEN', page: { kind: 'FINDING', id: '5' } })
  })

  it('keeps the error and clears loading when the stream fails', async () => {
    vi.stubGlobal('fetch', vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 7 }), { status: 200 }))
      .mockRejectedValueOnce(new Error('network')))
    const { result } = renderHook(() => useChatStream())
    await act(async () => { await result.current.send('Frage', 'FRAGE', { kind: 'START', id: '', label: 'Start' }) })
    expect(result.current.error).toMatch(/KI nicht erreichbar/)
    expect(result.current.loading).toBe(false)
  })

  it('aborting a stream clears its loading state', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(new Response(JSON.stringify({ id: 9 }), { status: 200 }))
      .mockImplementationOnce((_url: string, init?: RequestInit) => new Promise((_resolve, reject) => {
        init?.signal?.addEventListener('abort', () => reject(new DOMException('Aborted', 'AbortError')), { once: true })
      }))
    vi.stubGlobal('fetch', fetchMock)
    const { result } = renderHook(() => useChatStream())
    let pending: Promise<void> | undefined
    await act(async () => { pending = result.current.send('Frage', 'FRAGE', { kind: 'START', id: '', label: 'Start' }) })
    await waitFor(() => expect(result.current.loading).toBe(true))
    act(() => result.current.abort())
    await act(async () => { await pending })
    expect(result.current.loading).toBe(false)
  })
})
