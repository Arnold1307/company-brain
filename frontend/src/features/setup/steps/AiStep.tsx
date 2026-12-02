import { useEffect, useState } from 'react'
import { api, apiPaths, ApiError } from '../../../shared/api/client'
import type { AiProbeResult } from '../../../shared/api/client'
import { texts } from '../../../shared/texts.de'

type Props = {
  mode?: 'setup' | 'admin'
  setupCode?: string
  codeRequired?: boolean
  sources?: Record<string, 'ENV' | 'DB' | 'DEFAULT'>
  initialBaseUrl?: string
  initialChatModel?: string
  initialEmbeddingModel?: string
  onCompleted: () => void
}

export default function AiStep({
  mode = 'setup',
  setupCode = '',
  codeRequired = false,
  sources = {},
  initialBaseUrl = 'https://api.openai.com/v1',
  initialChatModel = '',
  initialEmbeddingModel = '',
  onCompleted,
}: Props) {
  const [baseUrl, setBaseUrl] = useState(initialBaseUrl)
  const [apiKey, setApiKey] = useState('')
  const [chatModel, setChatModel] = useState(initialChatModel)
  const [embeddingModel, setEmbeddingModel] = useState(initialEmbeddingModel)
  const [models, setModels] = useState<string[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [probeInfo, setProbeInfo] = useState<AiProbeResult | null>(null)

  const baseUrlFromEnv = sources.AI_BASE_URL === 'ENV'
  const apiKeyFromEnv = sources.AI_API_KEY === 'ENV'
  const chatFromEnv = sources.AI_CHAT_MODEL === 'ENV'
  const embedFromEnv = sources.AI_EMBEDDING_MODEL === 'ENV'

  useEffect(() => {
    if (mode === 'setup' && codeRequired) return
    let cancelled = false
    const loadModels = async () => {
      if (!baseUrl.trim()) return
      try {
        const headers: Record<string, string> = {}
        if (mode === 'setup' && setupCode) {
          headers['X-Setup-Code'] = setupCode
        }
        if (apiKey.trim()) {
          headers['X-AI-Key'] = apiKey.trim()
        }
        const endpoint = mode === 'admin' ? '/api/admin/settings/ai/models' : apiPaths.setupAiModels
        const res = await api<{ models: string[] }>(
          `${endpoint}?baseUrl=${encodeURIComponent(baseUrl.trim())}`,
          { headers },
        )
        if (!cancelled) {
          setModels(res.models ?? [])
        }
      } catch {
        if (!cancelled) {
          setModels([])
        }
      }
    }
    void loadModels()
    return () => {
      cancelled = true
    }
  }, [apiKey, baseUrl, codeRequired, mode, setupCode])

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError(null)
    const keyToSend = apiKey.trim()
    setApiKey('')
    setSubmitting(true)
    try {
      const headers: Record<string, string> = {}
      if (mode === 'setup' && setupCode) {
        headers['X-Setup-Code'] = setupCode
      }
      const endpoint = mode === 'admin' ? '/api/admin/settings/ai' : apiPaths.setupAi
      const res = await api<AiProbeResult>(endpoint, {
        method: 'POST',
        headers,
        body: JSON.stringify({
          baseUrl: baseUrl.trim(),
          apiKey: keyToSend,
          chatModel: chatModel.trim(),
          embeddingModel: embeddingModel.trim(),
        }),
      })
      setProbeInfo(res)
      onCompleted()
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.problem.detail ?? 'KI-Verbindung konnte nicht geprüft werden.')
      } else {
        setError('KI-Verbindung konnte nicht geprüft werden.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section>
      {mode === 'setup' && <p className="eyebrow">SCHRITT 4 VON 5</p>}
      <h1>KI-Anbieter verbinden</h1>
      <p className="page-lead">
        Jeder OpenAI-kompatible Anbieter wird unterstützt. Beim Speichern werden Chat und Embedding geprüft.
      </p>
      <form onSubmit={handleSubmit} className="stack">
        <label className="field">
          KI-Basis-URL
          <input
            type="url"
            aria-label="KI-Basis-URL"
            value={baseUrl}
            disabled={baseUrlFromEnv}
            onChange={(e) => setBaseUrl(e.target.value)}
            required
          />
          {baseUrlFromEnv && <small>{texts.fromEnvironment}</small>}
        </label>
        <label className="field">
          KI-API-Schlüssel
          <input
            type="password"
            aria-label="KI-API-Schlüssel"
            value={apiKey}
            disabled={apiKeyFromEnv}
            onChange={(e) => setApiKey(e.target.value)}
            autoComplete="off"
            required={!apiKeyFromEnv}
          />
          {apiKeyFromEnv && <small>{texts.fromEnvironment}</small>}
        </label>
        <label className="field">
          Chat-Modell
          {models.length > 0 ? (
            <select
              aria-label="Chat-Modell"
              value={chatModel}
              disabled={chatFromEnv}
              onChange={(e) => setChatModel(e.target.value)}
              required
            >
              <option value="">Bitte wählen …</option>
              {models.map((m) => (
                <option key={m} value={m}>
                  {m}
                </option>
              ))}
            </select>
          ) : (
            <input
              type="text"
              aria-label="Chat-Modell"
              value={chatModel}
              disabled={chatFromEnv}
              onChange={(e) => setChatModel(e.target.value)}
              required
            />
          )}
          {chatFromEnv && <small>{texts.fromEnvironment}</small>}
        </label>
        <label className="field">
          Embedding-Modell
          {models.length > 0 ? (
            <select
              aria-label="Embedding-Modell"
              value={embeddingModel}
              disabled={embedFromEnv}
              onChange={(e) => setEmbeddingModel(e.target.value)}
              required
            >
              <option value="">Bitte wählen …</option>
              {models.map((m) => (
                <option key={m} value={m}>
                  {m}
                </option>
              ))}
            </select>
          ) : (
            <input
              type="text"
              aria-label="Embedding-Modell"
              value={embeddingModel}
              disabled={embedFromEnv}
              onChange={(e) => setEmbeddingModel(e.target.value)}
              required
            />
          )}
          {embedFromEnv && <small>{texts.fromEnvironment}</small>}
        </label>
        {mode === 'setup' && codeRequired && (
          <p role="status">Bitte zuerst den Einrichtungscode oben übernehmen.</p>
        )}
        {probeInfo && (
          <p role="status">
            KI geprüft ({probeInfo.embeddingDimensions} Dimensionen).
          </p>
        )}
        {error && <p role="alert">{error}</p>}
        <button
          type="submit"
          className="button primary"
          disabled={submitting || (mode === 'setup' && codeRequired) || !baseUrl.trim() || (!apiKeyFromEnv && !apiKey.trim()) || !chatModel.trim() || !embeddingModel.trim()}
        >
          {mode === 'admin' ? 'KI prüfen & speichern' : 'Weiter'}
        </button>
      </form>
    </section>
  )
}
