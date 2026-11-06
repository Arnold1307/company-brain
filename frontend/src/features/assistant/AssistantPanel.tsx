import { useState, type FormEvent } from 'react'
import { usePageContext } from './usePageContext'
import { useChatStream } from './useChatStream'
import type { ChatMode } from './types'
import Answer from './Answer'

export default function AssistantPanel({ canPropose = false }: { canPropose?: boolean }) {
  const page = usePageContext()
  const chat = useChatStream()
  const [prompt, setPrompt] = useState('')
  const [mode, setMode] = useState<ChatMode>('FRAGE')
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!prompt.trim() || chat.loading) return
    void chat.send(prompt.trim(), mode, page)
  }

  return <div className="assistant-content">
    <p className="assistant-page-context">Sieht gerade: {page.label}{page.id ? ` ${page.id}` : ''}</p>
    <div className="assistant-thread" aria-live="polite">
      {chat.steps.map((step, index) => <p className="assistant-step" key={`${step}-${index}`}>{step}</p>)}
      {(chat.text || chat.citations.length > 0) && <Answer text={chat.text} citations={chat.citations} canPropose={canPropose} chatId={chat.chatId} />}
      {chat.error && <p role="alert" className="assistant-error">{chat.error}</p>}
    </div>
    <form className="assistant-compose" onSubmit={submit}>
      <label htmlFor="assistant-mode">Modus</label>
      <select id="assistant-mode" value={mode} onChange={(event) => setMode(event.target.value as ChatMode)}>
        <option value="FRAGE">Frage</option><option value="FEHLER">Fehler prüfen</option><option value="IDEEN">Ideen</option>
      </select>
      <label className="sr-only" htmlFor="assistant-question">Frage</label>
      <textarea id="assistant-question" aria-label="Frage an den Assistenten" rows={3} value={prompt} onChange={(event) => setPrompt(event.target.value)} placeholder="Was möchtest du wissen?" />
      <button type="submit" disabled={!prompt.trim() || chat.loading}>Senden</button>
      {chat.loading && <button type="button" onClick={chat.abort}>Abbrechen</button>}
    </form>
  </div>
}
