import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { api, apiPaths } from '../../shared/api/client'
import type { SetupStatus } from '../../shared/api/client'
import CodeAdminStep from './steps/CodeAdminStep'
import GitLabStep from './steps/GitLabStep'
import SourcesStep from './steps/SourcesStep'
import AiStep from './steps/AiStep'
import DoneStep from './steps/DoneStep'

type SetupStep = 1 | 2 | 3 | 4 | 5

const stepTitles: Record<SetupStep, string> = {
  1: 'Administrator anlegen',
  2: 'GitLab verbinden',
  3: 'Wissensquellen auswählen',
  4: 'KI verbinden',
  5: 'Einrichtung abgeschlossen',
}

function computeInitialStep(status: SetupStatus): SetupStep {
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
  const [pendingCode, setPendingCode] = useState('')
  const [stepOverride, setStepOverride] = useState<SetupStep | null>(null)

  const statusQuery = useQuery({
    queryKey: ['setup-status'],
    queryFn: () => api<SetupStatus>(apiPaths.setup),
  })

  if (statusQuery.isPending) {
    return <div role="status">Einrichtung wird geladen …</div>
  }
  if (statusQuery.isError || !statusQuery.data) {
    return (
      <main className="onboarding-page page">
        <p role="alert">Der Einrichtungsstatus konnte nicht geladen werden.</p>
        <button type="button" className="button primary" onClick={() => void statusQuery.refetch()}>
          Erneut versuchen
        </button>
      </main>
    )
  }

  const status = statusQuery.data
  const currentStep = stepOverride ?? computeInitialStep(status)
  const needsSetupCode = currentStep >= 2 && currentStep <= 4 && status.adminExists && !status.adminAuthenticated
  const codeRequired = needsSetupCode && !setupCode.trim()

  const refreshAndAdvance = async (nextStep: SetupStep) => {
    await queryClient.invalidateQueries({ queryKey: ['setup-status'] })
    setStepOverride(nextStep)
  }

  const handleConfirmSetupCode = (e: React.FormEvent) => {
    e.preventDefault()
    const trimmed = pendingCode.trim()
    if (!trimmed) return
    setSetupCode(trimmed)
  }

  return (
    <main className="onboarding-page page">
      <p className="setup-progress-label" aria-live="polite">
        Schritt {currentStep} von 5: {stepTitles[currentStep]}
      </p>
      <div
        className="onboarding-progress"
        role="progressbar"
        aria-label="Einrichtungsfortschritt"
        aria-valuemin={1}
        aria-valuemax={5}
        aria-valuenow={currentStep}
      >
        <span style={{ width: `${currentStep * 20}%` }} />
      </div>
      {needsSetupCode && (
        <form onSubmit={handleConfirmSetupCode} className="stack" aria-label="Einrichtungscode bestätigen">
          <p className="page-lead">
            Ein Administratorkonto ist bereits vorhanden. Melde dich an oder gib den Einrichtungscode aus dem Log des company-brain-Servers ein, um fortzufahren.
          </p>
          <label className="field">
            Einrichtungscode
            <input
              type="text"
              aria-label="Einrichtungscode"
              value={pendingCode}
              onChange={(e) => setPendingCode(e.target.value)}
              placeholder="XXXX-XXXX"
              required
            />
          </label>
          <button type="submit" className="button" disabled={!pendingCode.trim()}>
            Mit diesem Code fortfahren
          </button>
          {setupCode.trim() && <p role="status">Code eingegeben. Er wird beim nächsten Schritt geprüft.</p>}
        </form>
      )}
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
          codeRequired={codeRequired}
          sources={status.sources}
          onCompleted={() => void refreshAndAdvance(3)}
        />
      )}
      {currentStep === 3 && (
        <SourcesStep
          mode="setup"
          setupCode={setupCode}
          codeRequired={codeRequired}
          onCompleted={() => void refreshAndAdvance(4)}
        />
      )}
      {currentStep === 4 && (
        <AiStep
          mode="setup"
          setupCode={setupCode}
          codeRequired={codeRequired}
          sources={status.sources}
          onCompleted={() => void refreshAndAdvance(5)}
        />
      )}
      {currentStep === 5 && <DoneStep />}
    </main>
  )
}
