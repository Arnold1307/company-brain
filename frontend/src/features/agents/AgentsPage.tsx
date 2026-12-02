import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { api } from '../../shared/api/client'
import { texts } from '../../shared/texts.de'

type AgentJson = {
  id: number
  name: string
  description: string | null
  enabled: boolean
  trigger: 'MANUAL' | 'CRON' | 'WEBHOOK'
  cronExpression: string | null
  steps: Array<{ type: string; prompt: string; mode: string; sources: number[] }>
  maxRuntimeMin: number
  webhookPath?: string | null
  hasWebhookSecret?: boolean
}

type CreatedAgentResponse = {
  id: number
  webhookPath?: string | null
  webhookSecret?: string | null
}

type RotatedWebhookResponse = {
  webhookPath: string
  webhookSecret: string
}

type McpTokenView = {
  id: number
  name: string
  mcpUrl: string
  website: string | null
  updatedAt: string
}

export default function AgentsPage() {
  const queryClient = useQueryClient()
  const [agentName, setAgentName] = useState('')
  const [agentPrompt, setAgentPrompt] = useState('')
  const [trigger, setTrigger] = useState<'MANUAL' | 'CRON' | 'WEBHOOK'>('MANUAL')
  const [cronExpression, setCronExpression] = useState('0 8 * * 1-5')
  const [webhookCreds, setWebhookCreds] = useState<{ webhookPath: string; webhookSecret: string } | null>(null)

  const [tokenName, setTokenName] = useState('')
  const [mcpUrl, setMcpUrl] = useState('')
  const [authToken, setAuthToken] = useState('')

  const agentsQuery = useQuery({
    queryKey: ['agents'],
    queryFn: () => api<AgentJson[]>('/api/agents'),
  })
  const tokensQuery = useQuery({
    queryKey: ['mcp-tokens'],
    queryFn: () => api<McpTokenView[]>('/api/mcp-tokens'),
  })

  const createAgent = useMutation({
    mutationFn: () =>
      api<CreatedAgentResponse>('/api/agents', {
        method: 'POST',
        body: JSON.stringify({
          name: agentName.trim(),
          trigger,
          cronExpression: trigger === 'CRON' ? cronExpression.trim() : null,
          steps: [{ type: 'ASK', prompt: agentPrompt.trim(), mode: 'FRAGE', sources: [] }],
        }),
      }),
    onSuccess: async (data) => {
      setAgentName('')
      setAgentPrompt('')
      if (data.webhookPath && data.webhookSecret) {
        setWebhookCreds({ webhookPath: data.webhookPath, webhookSecret: data.webhookSecret })
      }
      await queryClient.invalidateQueries({ queryKey: ['agents'] })
    },
  })

  const rotateWebhook = useMutation({
    mutationFn: (id: number) =>
      api<RotatedWebhookResponse>(`/api/agents/${id}/webhook-secret/rotate`, { method: 'POST' }),
    onSuccess: async (data) => {
      setWebhookCreds(data)
      await queryClient.invalidateQueries({ queryKey: ['agents'] })
    },
  })

  const runAgent = useMutation({
    mutationFn: (id: number) => api<{ id: number }>(`/api/agents/${id}/runs`, { method: 'POST', body: '{}' }),
  })

  const saveToken = useMutation({
    mutationFn: () =>
      api<{ id: number }>('/api/mcp-tokens', {
        method: 'POST',
        body: JSON.stringify({ name: tokenName.trim(), mcpUrl: mcpUrl.trim(), authToken: authToken.trim() }),
      }),
    onSuccess: async () => {
      setTokenName('')
      setMcpUrl('')
      setAuthToken('')
      await queryClient.invalidateQueries({ queryKey: ['mcp-tokens'] })
    },
  })

  const submitAgent = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!agentName.trim() || !agentPrompt.trim()) return
    createAgent.mutate()
  }

  const submitToken = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!tokenName.trim() || !mcpUrl.trim() || !authToken.trim()) return
    saveToken.mutate()
  }

  return (
    <div className="page agents-page">
      <h1>{texts.agentsTitle}</h1>

      <section aria-label="Neuen Agenten erstellen">
        <h2>Agent anlegen</h2>
        <form onSubmit={submitAgent}>
          <label htmlFor="agent-name">Name</label>
          <input id="agent-name" value={agentName} onChange={(e) => setAgentName(e.target.value)} required />

          <label htmlFor="agent-trigger">Auslöser</label>
          <select
            id="agent-trigger"
            value={trigger}
            onChange={(e) => setTrigger(e.target.value as 'MANUAL' | 'CRON' | 'WEBHOOK')}
          >
            <option value="MANUAL">Manuell</option>
            <option value="CRON">Zeitplan (Cron)</option>
            <option value="WEBHOOK">Webhook (signiert)</option>
          </select>

          {trigger === 'CRON' && (
            <>
              <label htmlFor="agent-cron">Cron-Ausdruck</label>
              <input id="agent-cron" value={cronExpression} onChange={(e) => setCronExpression(e.target.value)} />
            </>
          )}

          <label htmlFor="agent-prompt">Frage / Aufgabe (Schritt 1)</label>
          <textarea id="agent-prompt" rows={3} value={agentPrompt} onChange={(e) => setAgentPrompt(e.target.value)} required />

          <button type="submit" disabled={!agentName.trim() || !agentPrompt.trim()}>
            Agent speichern
          </button>
        </form>

        {webhookCreds && (
          <div role="status" aria-label="Webhook-Zugangsdaten">
            <p>Pfad: <code>{webhookCreds.webhookPath}</code></p>
            <p>Secret (einmalig sichtbar): <code>{webhookCreds.webhookSecret}</code></p>
            <p>Header: <code>X-Agent-Signature-256</code> (HMAC-SHA256 <code>sha256=&lt;hex&gt;</code>)</p>
            <button type="button" onClick={() => setWebhookCreds(null)}>Schließen</button>
          </div>
        )}

        <ul>
          {(agentsQuery.data ?? []).map((agent) => (
            <li key={agent.id}>
              <strong>{agent.name}</strong> ({agent.trigger})
              {agent.trigger === 'WEBHOOK' && agent.webhookPath && (
                <span> — <code>{agent.webhookPath}</code></span>
              )}
              <button type="button" onClick={() => runAgent.mutate(agent.id)}>
                Jetzt ausführen
              </button>
              {agent.trigger === 'WEBHOOK' && (
                <button type="button" onClick={() => rotateWebhook.mutate(agent.id)}>
                  Secret rotieren
                </button>
              )}
            </li>
          ))}
        </ul>
      </section>

      <section aria-label="Persönliche MCP-Tokens">
        <h2>Persönliche MCP-Tokens (verschlüsselt)</h2>
        <form onSubmit={submitToken}>
          <label htmlFor="mcp-name">Server-Name</label>
          <input id="mcp-name" value={tokenName} onChange={(e) => setTokenName(e.target.value)} required />

          <label htmlFor="mcp-url">MCP-URL</label>
          <input id="mcp-url" value={mcpUrl} onChange={(e) => setMcpUrl(e.target.value)} placeholder="https://..." required />

          <label htmlFor="mcp-token">Auth-Token</label>
          <input id="mcp-token" type="password" value={authToken} onChange={(e) => setAuthToken(e.target.value)} required />

          <button type="submit" disabled={!tokenName.trim() || !mcpUrl.trim() || !authToken.trim()}>
            Token verschlüsselt speichern
          </button>
        </form>

        <ul>
          {(tokensQuery.data ?? []).map((t) => (
            <li key={t.id}>
              <strong>{t.name}</strong> – {t.mcpUrl}
            </li>
          ))}
        </ul>
      </section>
    </div>
  )
}
