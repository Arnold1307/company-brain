import { useQuery } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { api } from '../../shared/api/client'
import { texts } from '../../shared/texts.de'
import Answer from '../assistant/Answer'
import type { ChatMode } from '../assistant/types'
import { useChatStream } from '../assistant/useChatStream'
import ContextRing from './ContextRing'

export type CircleSummary = {
  id: number
  name: string
  description: string | null
  visibility: string
  owned: boolean
  items: Array<{ id: number; type: string; name: string; active: boolean; requiresAuth: boolean; payload: string }>
}

export type UploadSummary = {
  id: number
  filename: string
  contentType: string
  sizeBytes: number
  chunkCount?: number
  createdAt: string
}

export default function ChatPage() {
  const chat = useChatStream()
  const [prompt, setPrompt] = useState('')
  const [mode, setMode] = useState<ChatMode>('FRAGE')
  const [selectedCircleId, setSelectedCircleId] = useState<number | null>(null)
  const [selectedUploads, setSelectedUploads] = useState<number[]>([])
  const [webSearch, setWebSearch] = useState(false)

  const circlesQuery = useQuery({
    queryKey: ['context-circles'],
    queryFn: () => api<CircleSummary[]>('/api/context/circles'),
  })
  const uploadsQuery = useQuery({
    queryKey: ['context-uploads'],
    queryFn: () => api<UploadSummary[]>('/api/context/uploads'),
  })

  const circles = circlesQuery.data ?? []
  const uploads = uploadsQuery.data ?? []
  const selectedCircle = circles.find((c) => c.id === selectedCircleId) ?? null
  const circleChars = selectedCircle
    ? selectedCircle.items.filter((i) => i.active).reduce((sum, i) => sum + i.name.length + i.payload.length, 0)
    : 0

  const toggleUpload = (id: number) => {
    setSelectedUploads((current) =>
      current.includes(id) ? current.filter((item) => item !== id) : [...current, id].slice(0, 5),
    )
  }

  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!prompt.trim() || chat.loading) return
    void chat.send(
      prompt.trim(),
      mode,
      { kind: 'START', label: 'Wissens-Chat' },
      [],
      { circleId: selectedCircleId, uploadIds: selectedUploads, webSearch },
    )
  }

  return (
    <div className="page chat-page">
      <h1>{texts.chatTitle}</h1>
      <ContextRing
        questionChars={prompt.length}
        circleChars={circleChars}
        uploadCount={selectedUploads.length}
        webSearch={webSearch}
      />
      <form className="chat-compose" onSubmit={submit}>
        <div className="chat-controls">
          <label htmlFor="chat-mode">Modus</label>
          <select id="chat-mode" value={mode} onChange={(e) => setMode(e.target.value as ChatMode)}>
            <option value="FRAGE">Frage</option>
            <option value="FEHLER">Fehler prüfen</option>
            <option value="IDEEN">Ideen</option>
          </select>

          <label htmlFor="chat-circle">Kontext-Zirkel</label>
          <select
            id="chat-circle"
            aria-label="Kontext-Zirkel auswählen"
            value={selectedCircleId ?? ''}
            onChange={(e) => setSelectedCircleId(e.target.value ? Number(e.target.value) : null)}
          >
            <option value="">Kein Zirkel</option>
            {circles.map((circle) => (
              <option key={circle.id} value={circle.id}>
                {circle.name}
              </option>
            ))}
          </select>

          <label>
            <input
              type="checkbox"
              checked={webSearch}
              onChange={(e) => setWebSearch(e.target.checked)}
            />
            Websuche (SearXNG) einbeziehen
          </label>
        </div>

        {uploads.length > 0 && (
          <fieldset className="chat-uploads-picker">
            <legend>Ad-hoc-Uploads anhängen (max. 5)</legend>
            {uploads.map((u) => (
              <label key={u.id}>
                <input
                  type="checkbox"
                  checked={selectedUploads.includes(u.id)}
                  onChange={() => toggleUpload(u.id)}
                />
                {u.filename}
              </label>
            ))}
          </fieldset>
        )}

        <label htmlFor="chat-input">Frage</label>
        <textarea
          id="chat-input"
          rows={4}
          value={prompt}
          onChange={(e) => setPrompt(e.target.value)}
          placeholder="Frage an deine freigegebenen Quellen stellen …"
        />
        <button type="submit" disabled={!prompt.trim() || chat.loading}>
          Frage senden
        </button>
      </form>

      <div className="chat-output" aria-live="polite">
        {chat.steps.map((step, idx) => (
          <p key={`${step}-${idx}`} className="assistant-step">
            {step}
          </p>
        ))}
        {(chat.text || chat.citations.length > 0) && (
          <Answer text={chat.text} citations={chat.citations} canPropose={false} chatId={chat.chatId} />
        )}
        {chat.error && (
          <p role="alert" className="assistant-error">
            {chat.error}
          </p>
        )}
      </div>
    </div>
  )
}
