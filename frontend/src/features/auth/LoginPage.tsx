import { useMutation } from '@tanstack/react-query'
import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { api, apiPaths, ApiError } from '../../shared/api/client'
import type { Session } from '../../shared/api/client'
import { texts } from '../../shared/texts.de'
import Logo from '../../shared/ui/Logo'

type Props = { sso?: { displayName: string } | null; activation?: boolean }

function safeNext(value: string | null) {
  return value?.startsWith('/') && !value.startsWith('//') ? value : '/vault'
}

export default function LoginPage({ sso = import.meta.env.VITE_ENTRA_LOGIN_URL ? { displayName: 'Microsoft Entra ID' } : null, activation = false }: Props) {
  const location = useLocation()
  const navigate = useNavigate()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const activationToken = new URLSearchParams(location.search).get('token') ?? ''
  const mutation = useMutation<Session | undefined, Error>({
    mutationFn: async (): Promise<Session | undefined> => {
      if (activation) { await api<undefined>(apiPaths.activate, { method: 'POST', body: JSON.stringify({ token: activationToken, password }) }); return undefined }
      return api<Session>(apiPaths.session, { method: 'POST', body: JSON.stringify({ email, password }) })
    },
    onSuccess: (session) => {
      if (activation) { navigate('/login', { replace: true }); return }
      if (!session) return
      const value = session
      const next = safeNext(new URLSearchParams(location.search).get('next'))
      navigate(value.onboarding?.completed ? next : '/onboarding', { replace: true, state: location.state })
    },
    onError: (cause) => {
      if (cause instanceof ApiError && (cause.status === 401 || cause.problem.code === 'SIGN_IN_FAILED')) setError(texts.signInFailed)
      else if (cause instanceof ApiError && (cause.status === 410 || cause.problem.code === 'LINK_INVALID')) setError(texts.expiredLink)
      else setError('Die Anmeldung ist gerade nicht möglich. Bitte versuche es erneut.')
    },
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setError('')
    if (activation && password.length < 12) { setError(texts.passwordMinimum); return }
    mutation.mutate()
  }

  return <main className="auth-page">
    <section className="auth-card" aria-labelledby="auth-title">
      <Link className="auth-brand" to="/login"><Logo /><span>Open Brain</span></Link>
      <p className="eyebrow">WISSEN, DAS WEITERDENKT</p>
      <h1 id="auth-title">{activation ? 'Konto einrichten' : 'Willkommen zurück'}</h1>
      <p className="auth-intro">{activation ? 'Vergib ein sicheres Passwort für dein Konto.' : 'Melde dich mit deinem Unternehmenskonto an.'}</p>
      <form onSubmit={submit}>
        {activation ? <label htmlFor="password">Neues Passwort<input id="password" type="password" autoComplete="new-password" value={password} onChange={(event) => setPassword(event.target.value)} required minLength={12} /></label> : <>
          <label htmlFor="email">E-Mail<input id="email" type="email" autoComplete="username" value={email} onChange={(event) => setEmail(event.target.value)} required /></label>
          <label htmlFor="password">Passwort<input id="password" type="password" autoComplete="current-password" value={password} onChange={(event) => setPassword(event.target.value)} required /></label>
        </>}
        {error && <p role="alert" className="form-error">{error}</p>}
        <button className="button primary full" type="submit" disabled={mutation.isPending}>{activation ? 'Konto aktivieren' : texts.signIn}</button>
      </form>
      {!activation && sso && <div className="sso-block"><span>oder</span><a className="button full" href={import.meta.env.VITE_ENTRA_LOGIN_URL}>{`Mit ${sso.displayName} anmelden`}</a></div>}
      {!activation && <p className="auth-help">Passwort vergessen? Dein Administrator schickt dir einen neuen Link.</p>}
    </section>
  </main>
}
