import type { paths } from './schema'

export type ApiProblem = { code?: string; detail?: string; status?: number }
export type Session = {
  id: number
  name: string
  email: string
  role: string
  gitlab: { state: string; username?: string | null; expiresAt?: string | null; canPropose: boolean }
  onboarding: { completed: boolean; step: number }
  sso: { displayName: string } | null
}
export type Status = {
  sources: Array<{ id: number; name: string; kind: string; refs: Array<{ ref: string; activeCommit: string | null; lastAttemptAt: string | null; lastSuccessAt: string | null; error: string | null; warnings: string[] }> }>
  notes: Array<{ source: number | null; area: string; message: string }>
}
export type GitLabConnection = {
  state: 'NOT_CONNECTED' | 'CONNECTED' | 'EXPIRED'
  username?: string | null
  expiresAt?: string | null
  canPropose: boolean
  scopes?: string[] | null
  baseUrl: string
}
export type OnboardingSettings = {
  step: number
  completed: boolean
  workStyle: 'BUSINESS' | 'DEVELOPMENT' | 'LEAD'
  usesObsidian: boolean
  notifyByEmail: boolean
}
export type AdminUser = { id: number; email: string; name: string; role: 'ADMIN' | 'USER'; status: 'INVITED' | 'ACTIVE' | 'DEACTIVATED'; gitlabUsername?: string | null; lastLoginAt?: string | null }
export type AdminUsersPage = { items: AdminUser[]; page: number; size: number; total: number }
export type OneTimeLinkResponse = { id: number; email?: string; name?: string; role?: string; status?: string; link: string }

export class ApiError extends Error {
  readonly status: number
  readonly problem: ApiProblem
  constructor(status: number, problem: ApiProblem) {
    super(problem.detail ?? 'Anfrage fehlgeschlagen')
    this.status = status
    this.problem = problem
  }
}

function csrfToken() {
  return document.cookie.split('; ').find((part) => part.startsWith('XSRF-TOKEN='))?.split('=').slice(1).join('=')
}

export async function api<T>(path: keyof paths | string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers)
  if (init.body && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json')
  const token = csrfToken()
  if (token && !['GET', 'HEAD', 'OPTIONS'].includes((init.method ?? 'GET').toUpperCase())) {
    headers.set('X-XSRF-TOKEN', decodeURIComponent(token))
  }
  const response = await fetch(path, { ...init, headers, credentials: 'same-origin' })
  if (!response.ok) {
    let problem: ApiProblem = {}
    try { problem = await response.json() as ApiProblem } catch { /* response may have no body */ }
    throw new ApiError(response.status, problem)
  }
  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

export const apiPaths = { session: '/api/session', status: '/api/status', activate: '/api/account/activate', gitlabConnection: '/api/gitlab-connection', onboarding: '/api/onboarding', sources: '/api/me/sources', adminUsers: '/api/admin/users' } as const
