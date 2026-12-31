import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api } from '../../shared/api/client'
import type { components } from '../../shared/api/schema'
import { texts } from '../../shared/texts.de'

const endpoint = '/api/account/mcp-access-tokens'
type Metadata = components['schemas']['Metadata']
type Issued = components['schemas']['Issued']

export default function PersonalMcpTokens() {
  const queryClient = useQueryClient()
  const [name, setName] = useState('')
  const [secret, setSecret] = useState<string | null>(null)
  const query = useQuery({
    queryKey: ['personal-mcp-tokens'],
    queryFn: async () => (await api<Metadata[]>(endpoint)).map((item) => {
      if (typeof item.id !== 'number' || typeof item.name !== 'string' || typeof item.expiresAt !== 'string' || !Number.isFinite(Date.parse(item.expiresAt))) {
        throw new Error('Invalid MCP token metadata')
      }
      return { ...item, id: item.id, name: item.name, expiresAt: item.expiresAt }
    }),
  })
  const create = useMutation({
    gcTime: 0,
    mutationFn: async () => {
      const result = await api<Issued>(endpoint, { method: 'POST', body: JSON.stringify({ name: name.trim() }) })
      if (typeof result.token !== 'string' || !result.token) throw new Error('Missing MCP token')
      return result.token
    },
    onSuccess: async (token) => {
      setSecret(token)
      setName('')
      await queryClient.invalidateQueries({ queryKey: ['personal-mcp-tokens'] })
    },
  })
  const revoke = useMutation({
    mutationFn: (id: number) => api<undefined>(`${endpoint}/${id}`, { method: 'DELETE' }),
    onSuccess: async () => { await queryClient.invalidateQueries({ queryKey: ['personal-mcp-tokens'] }) },
  })
  return <section>
    <h2>{texts.mcpTokensTitle}</h2><p>{texts.mcpTokensHelp}</p>
    <form onSubmit={(event) => { event.preventDefault(); create.mutate() }}>
      <label>{texts.mcpTokenName}<input value={name} onChange={(event) => setName(event.target.value)} maxLength={100} required /></label>
      <button type="submit" disabled={create.isPending || !name.trim()}>{texts.mcpTokenCreate}</button>
    </form>
    {create.isError && <p role="alert">{texts.mcpTokenCreateError}</p>}
    {secret && <div role="status"><p>{texts.mcpTokenSecret}</p><code>{secret}</code>
      <button type="button" onClick={() => { setSecret(null); create.reset() }}>{texts.mcpTokenHide}</button>
    </div>}
    {query.isPending && <p role="status">{texts.mcpTokensLoading}</p>}
    {query.isError && <p role="alert">{texts.mcpTokensError}</p>}
    {query.data && <ul>{query.data.map((item) => <li key={item.id}>
      {item.name} · {texts.mcpTokenExpires}: {new Date(item.expiresAt).toLocaleDateString('de-DE')}
      {item.revokedAt ? ` · ${texts.mcpTokenRevoked}` : <button type="button" disabled={revoke.isPending} onClick={() => revoke.mutate(item.id)}>{texts.mcpTokenRevoke}: {item.name}</button>}
    </li>)}</ul>}
    {revoke.isError && <p role="alert">{texts.mcpTokenRevokeError}</p>}
  </section>
}
