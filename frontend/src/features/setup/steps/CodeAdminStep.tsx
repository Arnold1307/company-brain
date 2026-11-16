import { useState } from 'react'
import { api, apiPaths, ApiError } from '../../../shared/api/client'
import { texts } from '../../../shared/texts.de'

type Props = {
  setupCode: string
  onSetupCodeChange: (code: string) => void
  onCompleted: () => void
}

export default function CodeAdminStep({ setupCode, onSetupCodeChange, onCompleted }: Props) {
  const [email, setEmail] = useState('')
  const [name, setName] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError(null)
    if (password.length < 12) {
      setError(texts.passwordMinimum)
      return
    }
    setSubmitting(true)
    try {
      await api(apiPaths.setupAdmin, {
        method: 'POST',
        headers: { 'X-Setup-Code': setupCode.trim() },
        body: JSON.stringify({ email: email.trim(), name: name.trim(), password }),
      })
      setPassword('')
      onCompleted()
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.problem.code === 'SETUP_CODE_INVALID') {
          setError('Der Einrichtungscode stimmt nicht.')
        } else if (err.problem.code === 'SETUP_DONE') {
          onCompleted()
          return
        } else {
          setError(err.problem.detail ?? 'Administrator konnte nicht angelegt werden.')
        }
      } else {
        setError('Administrator konnte nicht angelegt werden.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section>
      <p className="eyebrow">SCHRITT 1 VON 5</p>
      <h1>Ersten Administrator anlegen</h1>
      <p className="page-lead">
        Gib den 8-stelligen Einrichtungscode aus dem Server-Log (<code>docker compose logs app</code>) ein und lege das erste Administrator-Konto an.
      </p>
      <form onSubmit={handleSubmit} className="stack">
        <label className="field">
          Einrichtungscode
          <input
            type="text"
            value={setupCode}
            onChange={(e) => onSetupCodeChange(e.target.value)}
            placeholder="XXXX-XXXX"
            required
          />
        </label>
        <label className="field">
          E-Mail-Adresse
          <input
            type="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            required
          />
        </label>
        <label className="field">
          Name
          <input
            type="text"
            value={name}
            onChange={(e) => setName(e.target.value)}
            required
          />
        </label>
        <label className="field">
          Passwort
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            minLength={12}
            required
          />
        </label>
        {error && <p role="alert">{error}</p>}
        <button
          type="submit"
          className="button primary"
          disabled={submitting || !setupCode.trim() || !email.trim() || !name.trim() || password.length < 12}
        >
          Weiter
        </button>
      </form>
    </section>
  )
}
