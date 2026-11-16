import { useCallback, useEffect, useRef, useState } from 'react'
import { api, fetchWithCsrf } from '../../shared/api/client'
import type { ChatCitation, ChatMode, PageContext } from './types'

type ChatCreated = { id: number }
type State = { text: string; steps: string[]; citations: ChatCitation[]; error: string; loading: boolean }
const initial: State = { text: '', steps: [], citations: [], error: '', loading: false }

function abortError(error: unknown) { return error instanceof DOMException && error.name === 'AbortError' }

export type ChatExtraOptions = {
  circleId?: number | null
  uploadIds?: number[]
  webSearch?: boolean
}

export function useChatStream() {
  const [chatId, setChatId] = useState<number | null>(null)
  const [state, setState] = useState<State>(initial)
  const controller = useRef<AbortController | null>(null)

  const abort = useCallback(() => {
    controller.current?.abort()
    controller.current = null
    setState((current) => ({ ...current, loading: false }))
  }, [])

  useEffect(() => () => { controller.current?.abort() }, [])

  const send = useCallback(async (text: string, mode: ChatMode, page: PageContext, sources: number[] = [], extra: ChatExtraOptions = {}) => {
    controller.current?.abort()
    const nextController = new AbortController()
    controller.current = nextController
    setState({ ...initial, loading: true })
    try {
      let currentChatId = chatId
      if (currentChatId === null) {
        const created = await api<ChatCreated>('/api/chats', { method: 'POST', body: '{}' })
        currentChatId = created.id
        setChatId(created.id)
      }
      const response = await fetchWithCsrf(`/api/chats/${currentChatId}/messages`, {
        method: 'POST',
        signal: nextController.signal,
        body: JSON.stringify({
          text,
          mode,
          sources,
          circleId: extra.circleId ?? null,
          uploadIds: extra.uploadIds ?? [],
          webSearch: Boolean(extra.webSearch),
          page: { kind: page.kind, id: page.id ?? '', source: page.source, path: page.path },
        }),
      })
      if (!response.ok) throw new Error('stream request failed')
      if (!response.body) throw new Error('stream body unavailable')
      const reader = response.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''
      const handleBlock = (block: string) => {
        let event = 'message'
        const data: string[] = []
        for (const line of block.split(/\r?\n/)) {
          if (line.startsWith('event:')) event = line.slice(6).trim()
          else if (line.startsWith('data:')) data.push(line.slice(5).trimStart())
        }
        const value = data.join('\n')
        if (!data.length) return
        if (event === 'step') setState((current) => ({ ...current, steps: [...current.steps, value] }))
        else if (event === 'delta') setState((current) => ({ ...current, text: current.text + value }))
        else if (event === 'citation') {
          try { const citation = JSON.parse(value) as ChatCitation; setState((current) => ({ ...current, citations: [...current.citations, citation] })) }
          catch { /* Invalid citation events are ignored; the answer text remains readable. */ }
        } else if (event === 'error') setState((current) => ({ ...current, error: value || 'KI nicht erreichbar.' }))
      }
      while (true) {
        const { value, done } = await reader.read()
        buffer += decoder.decode(value, { stream: !done })
        const blocks = buffer.split(/\r?\n\r?\n/)
        buffer = blocks.pop() ?? ''
        blocks.forEach(handleBlock)
        if (done) { if (buffer.trim()) handleBlock(buffer); break }
      }
    } catch (error) {
      if (!abortError(error)) setState((current) => ({ ...current, error: 'KI nicht erreichbar. Bitte später erneut versuchen.' }))
    } finally {
      if (controller.current === nextController) {
        controller.current = null
        setState((current) => ({ ...current, loading: false }))
      }
    }
  }, [chatId])

  return { ...state, chatId, send, abort }
}
