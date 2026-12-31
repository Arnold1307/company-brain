import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { api, fetchWithCsrf } from '../../shared/api/client'
import { texts } from '../../shared/texts.de'
import type { CircleSummary, UploadSummary } from '../chat/ChatPage'

type UploadSearchHit = {
  uploadId: number
  filename: string
  contentType: string
  snippet: string
  rank: number
}

export default function ContextPage() {
  const queryClient = useQueryClient()
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [visibility, setVisibility] = useState<'private' | 'shared'>('private')
  const [itemName, setItemName] = useState('')
  const [itemType, setItemType] = useState('prompt')
  const [itemPayload, setItemPayload] = useState('')
  const [searchQuery, setSearchQuery] = useState('')
  const [searchHits, setSearchHits] = useState<UploadSearchHit[] | null>(null)
  const [error, setError] = useState('')

  const circlesQuery = useQuery({
    queryKey: ['context-circles'],
    queryFn: () => api<CircleSummary[]>('/api/context/circles'),
  })
  const uploadsQuery = useQuery({
    queryKey: ['context-uploads'],
    queryFn: () => api<UploadSummary[]>('/api/context/uploads'),
  })

  const createCircle = useMutation({
    mutationFn: async () => {
      const items = itemName.trim()
        ? [
            {
              type: itemType,
              name: itemName.trim(),
              active: true,
              requiresAuth: false,
              payload: JSON.stringify({ content: itemPayload }),
            },
          ]
        : []
      return api<{ id: number }>('/api/context/circles', {
        method: 'POST',
        body: JSON.stringify({ name: name.trim(), description: description.trim() || null, visibility, items }),
      })
    },
    onSuccess: async () => {
      setName('')
      setDescription('')
      setItemName('')
      setItemPayload('')
      setError('')
      await queryClient.invalidateQueries({ queryKey: ['context-circles'] })
    },
    onError: () => setError('Zirkel konnte nicht gespeichert werden.'),
  })

  const deleteCircle = useMutation({
    mutationFn: (id: number) => api<undefined>(`/api/context/circles/${id}`, { method: 'DELETE' }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['context-circles'] }),
  })

  const uploadFile = useMutation({
    mutationFn: async (file: File) => {
      const form = new FormData()
      form.append('file', file)
      const response = await fetchWithCsrf('/api/context/uploads', { method: 'POST', body: form })
      if (!response.ok) throw new Error('Upload fehlgeschlagen')
      return response.json() as Promise<{ id: number }>
    },
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['context-uploads'] }),
    onError: () => setError('Datei-Upload fehlgeschlagen.'),
  })

  const deleteUpload = useMutation({
    mutationFn: (id: number) => api<undefined>(`/api/context/uploads/${id}`, { method: 'DELETE' }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['context-uploads'] }),
  })

  const searchUploads = useMutation({
    mutationFn: (q: string) => api<UploadSearchHit[]>(`/api/context/uploads/search?q=${encodeURIComponent(q)}`),
    onSuccess: (hits) => {
      setError('')
      setSearchHits(hits)
    },
    onError: () => setError('Upload-Suche fehlgeschlagen.'),
  })

  const submitCircle = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (!name.trim()) return
    createCircle.mutate()
  }

  const submitSearch = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    const trimmed = searchQuery.trim()
    if (!trimmed) {
      setSearchHits(null)
      return
    }
    searchUploads.mutate(trimmed)
  }

  return (
    <div className="page context-page">
      <h1>{texts.contextTitle}</h1>
      {error && <p role="alert">{error}</p>}

      <section aria-label="Neuen Kontext-Zirkel anlegen">
        <h2>Kontext-Zirkel erstellen</h2>
        <form onSubmit={submitCircle}>
          <label htmlFor="circle-name">Name</label>
          <input id="circle-name" value={name} onChange={(e) => setName(e.target.value)} required />

          <label htmlFor="circle-desc">Beschreibung</label>
          <input id="circle-desc" value={description} onChange={(e) => setDescription(e.target.value)} />

          <label htmlFor="circle-vis">Sichtbarkeit</label>
          <select
            id="circle-vis"
            value={visibility}
            onChange={(e) => setVisibility(e.target.value as 'private' | 'shared')}
          >
            <option value="private">Privat</option>
            <option value="shared">Geteilt</option>
          </select>

          <label htmlFor="circle-item-type">Elementtyp</label>
          <select id="circle-item-type" value={itemType} onChange={(e) => setItemType(e.target.value)}>
            <option value="prompt">Prompt</option>
            <option value="skill">Skill</option>
            <option value="data">Daten</option>
            <option value="mcp">MCP-Hinweis</option>
          </select>

          <label htmlFor="circle-item-name">Elementname</label>
          <input id="circle-item-name" value={itemName} onChange={(e) => setItemName(e.target.value)} />

          <label htmlFor="circle-item-payload">Inhalt</label>
          <textarea id="circle-item-payload" rows={3} value={itemPayload} onChange={(e) => setItemPayload(e.target.value)} />

          <button type="submit" disabled={!name.trim() || createCircle.isPending}>
            Zirkel speichern
          </button>
        </form>
      </section>

      <section aria-label="Gespeicherte Kontext-Zirkel">
        <h2>Gespeicherte Kontext-Zirkel</h2>
        <ul>
          {(circlesQuery.data ?? []).map((circle) => (
            <li key={circle.id}>
              <strong>{circle.name}</strong> ({circle.visibility}) – {circle.items.length} Elemente
              {circle.owned && (
                <button type="button" onClick={() => deleteCircle.mutate(circle.id)}>
                  Löschen
                </button>
              )}
            </li>
          ))}
        </ul>
      </section>

      <section aria-label="Ad-hoc-Uploads">
        <h2>Ad-hoc-Uploads (PostgreSQL)</h2>
        <label htmlFor="upload-file">Datei hochladen</label>
        <input
          id="upload-file"
          type="file"
          onChange={(e) => {
            const file = e.target.files?.[0]
            if (file) uploadFile.mutate(file)
          }}
        />
        <form onSubmit={submitSearch}>
          <label htmlFor="upload-search">Uploads durchsuchen</label>
          <input
            id="upload-search"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Suchbegriff"
          />
          <button type="submit" disabled={!searchQuery.trim()}>Suchen</button>
        </form>
        {searchHits !== null && (
          <div aria-label="Suchergebnisse Uploads">
            {searchHits.length === 0 ? (
              <p>Keine Treffer gefunden.</p>
            ) : (
              <ul>
                {searchHits.map((hit, idx) => (
                  <li key={`${hit.uploadId}-${idx}`}>
                    <strong>{hit.filename}</strong>: {hit.snippet}
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}
        <ul>
          {(uploadsQuery.data ?? []).map((u) => (
            <li key={u.id}>
              <span>{u.filename}</span> ({u.sizeBytes} Bytes
              {u.chunkCount && u.chunkCount > 0 ? `, ${u.chunkCount} Abschnitte` : ''})
              <button type="button" onClick={() => deleteUpload.mutate(u.id)}>
                Entfernen
              </button>
            </li>
          ))}
        </ul>
      </section>
    </div>
  )
}
