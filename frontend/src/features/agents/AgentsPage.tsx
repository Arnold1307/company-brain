import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { api } from '../../shared/api/client'
import { texts } from '../../shared/texts.de'

type AgentJson = {
  id: number
  name: string
  description: string | null
  enabled: boolean
  trigger: string
  cronExpression: string | null
  steps: Array<{ type: string; prompt: string; mode: string; sources: number[] }>
  maxRuntimeMin: number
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
  const [trigger, setTrigger] = useState<'MANUAL' | 'CRON'>('MANUAL')
  const [cronExpression, setCronExpression] = useState('0 8 * * 1-5')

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
      api<{ id: number }>('/api/agents', {
        method: 'POST',
        body: JSON.stringify({
          name: agentName.trim(),
          trigger,
          cronExpression: trigger === 'CRON' ? cronExpression.trim() : null,
          steps: [{ type: 'ASK', prompt: agentPrompt.trim(), mode: 'FRAGE', sources: [] }],
        }),
      }),
    onSuccess: async () => {
      setAgentName('')
      setAgentPrompt('')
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
            onChange={(e) => setTrigger(e.target.value as 'MANUAL' | 'CRON')}
          >
            <option value="MANUAL">Manuell</option>
            <option value="CRON">Zeitplan (Cron)</option>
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

        <ul>
          {(agentsQuery.data ?? []).map((agent) => (
            <li key={agent.id}>
              <strong>{agent.name}</strong> ({agent.trigger})
              <button type="button" onClick={() => runAgent.mutate(agent.id)}>
                Jetzt ausführen
              </button>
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
