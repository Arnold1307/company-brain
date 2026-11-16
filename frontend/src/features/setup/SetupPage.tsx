import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api, apiPaths } from '../../shared/api/client'
import type { SetupStatus } from '../../shared/api/client'
import CodeAdminStep from './steps/CodeAdminStep'
import GitLabStep from './steps/GitLabStep'
import SourcesStep from './steps/SourcesStep'
import AiStep from './steps/AiStep'
import DoneStep from './steps/DoneStep'

function computeInitialStep(status: SetupStatus): number {
  if (!status.adminExists) return 1
  if (status.missing.includes('GITLAB_PAT') || status.missing.includes('GITLAB_URL')) return 2
  if (!status.vaultChosen) return 3
  if (
    status.missing.includes('AI_BASE_URL') ||
    status.missing.includes('AI_API_KEY') ||
    status.missing.includes('AI_CHAT_MODEL') ||
    status.missing.includes('AI_EMBEDDING_MODEL')
  ) {
    return 4
  }
  return 5
}

export default function SetupPage() {
  const queryClient = useQueryClient()
  const [setupCode, setSetupCode] = useState('')
  const [stepOverride, setStepOverride] = useState<number | null>(null)

  const statusQuery = useQuery({
    queryKey: ['setup-status'],
    queryFn: () => api<SetupStatus>(apiPaths.setup),
  })

  if (statusQuery.isPending) {
    return <div role="status">Einrichtung wird geladen …</div>
  }
  if (statusQuery.isError || !statusQuery.data) {
    return <p role="alert">Der Einrichtungsstatus konnte nicht geladen werden.</p>
  }

  const status = statusQuery.data
  const currentStep = stepOverride ?? computeInitialStep(status)

  const refreshAndAdvance = async (nextStep: number) => {
    await queryClient.invalidateQueries({ queryKey: ['setup-status'] })
    setStepOverride(nextStep)
  }

  return (
    <main className="onboarding-page page">
      <div className="onboarding-progress" aria-label={`Schritt ${currentStep} von 5`}>
        <span style={{ width: `${currentStep * 20}%` }} />
      </div>
      {currentStep === 1 && (
        <CodeAdminStep
          setupCode={setupCode}
          onSetupCodeChange={setSetupCode}
          onCompleted={() => void refreshAndAdvance(2)}
        />
      )}
      {currentStep === 2 && (
        <GitLabStep
          mode="setup"
          setupCode={setupCode}
          sources={status.sources}
          onCompleted={() => void refreshAndAdvance(3)}
        />
      )}
      {currentStep === 3 && (
        <SourcesStep
          mode="setup"
          setupCode={setupCode}
          onCompleted={() => void refreshAndAdvance(4)}
        />
      )}
      {currentStep === 4 && (
        <AiStep
          mode="setup"
          setupCode={setupCode}
          sources={status.sources}
          onCompleted={() => void refreshAndAdvance(5)}
        />
      )}
      {currentStep === 5 && <DoneStep />}
    </main>
  )
}
