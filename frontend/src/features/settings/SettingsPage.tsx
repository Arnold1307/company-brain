import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api, apiPaths } from '../../shared/api/client'
import GitLabStep from '../setup/steps/GitLabStep'
import AiStep from '../setup/steps/AiStep'

type AdminSettingEntry = {
  secret: boolean
  set: boolean
  value?: string | null
  source?: 'ENV' | 'DB' | 'DEFAULT' | null
}

type AdminSettingsMap = Record<string, AdminSettingEntry>

export default function SettingsPage() {
  const queryClient = useQueryClient()
  const [savedNotice, setSavedNotice] = useState<string | null>(null)

  const settingsQuery = useQuery({
    queryKey: ['admin-settings'],
    queryFn: () => api<AdminSettingsMap>(apiPaths.adminSettings),
  })

  if (settingsQuery.isPending) {
    return <div role="status">Einstellungen werden geladen …</div>
  }
  if (settingsQuery.isError || !settingsQuery.data) {
    return <p role="alert">Einstellungen konnten nicht geladen werden.</p>
  }

  const data = settingsQuery.data
  const sources: Record<string, 'ENV' | 'DB' | 'DEFAULT'> = {}
  for (const [k, v] of Object.entries(data)) {
    if (v.source) sources[k] = v.source
  }

  return (
    <div className="page stack">
      <h1>Einstellungen</h1>
      <p className="page-lead">
        Änderungen an GitLab- und KI-Zugangsdaten wirken sofort ohne Neustart. Werte aus Umgebungsvariablen sind schreibgeschützt.
      </p>
      {savedNotice && <p role="status">{savedNotice}</p>}
      <GitLabStep
        mode="admin"
        sources={sources}
        initialUrl={data.GITLAB_URL?.value ?? 'https://gitlab.com'}
        onCompleted={() => {
          setSavedNotice('GitLab-Einstellungen gespeichert.')
          void queryClient.invalidateQueries({ queryKey: ['admin-settings'] })
        }}
      />
      <AiStep
        mode="admin"
        sources={sources}
        initialBaseUrl={data.AI_BASE_URL?.value ?? 'https://api.openai.com/v1'}
        initialChatModel={data.AI_CHAT_MODEL?.value ?? ''}
        initialEmbeddingModel={data.AI_EMBEDDING_MODEL?.value ?? ''}
        onCompleted={() => {
          setSavedNotice('KI-Einstellungen gespeichert.')
          void queryClient.invalidateQueries({ queryKey: ['admin-settings'] })
        }}
      />
    </div>
  )
}
