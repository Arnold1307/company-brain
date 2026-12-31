import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api, apiPaths } from '../../shared/api/client'
import type { SourcesSelection } from '../../shared/api/client'
import SourcesStep from '../setup/steps/SourcesStep'

export default function SourcesPage() {
  const queryClient = useQueryClient()
  const [saved, setSaved] = useState(false)

  const sourcesQuery = useQuery({
    queryKey: ['admin-sources'],
    queryFn: () => api<SourcesSelection>(apiPaths.adminSources),
  })

  if (sourcesQuery.isPending) {
    return <div role="status">Quellen werden geladen …</div>
  }
  if (sourcesQuery.isError || !sourcesQuery.data) {
    return <p role="alert">Quellen konnten nicht geladen werden.</p>
  }

  return (
    <div className="page stack">
      {saved && <p role="status">Quellen wurden aktualisiert.</p>}
      <SourcesStep
        mode="admin"
        initialSelection={sourcesQuery.data}
        onCompleted={() => {
          setSaved(true)
          void queryClient.invalidateQueries({ queryKey: ['admin-sources'] })
        }}
      />
    </div>
  )
}
