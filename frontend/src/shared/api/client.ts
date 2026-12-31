import type { paths } from './schema'

export type ApiProblem = { code?: string; detail?: string; status?: number; conflicts?: string[] }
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
export type UserSource = { id: number; name: string; kind: 'VAULT' | 'PROJECT'; canPropose: boolean }
export type VaultTree = { notes: Array<{ path: string; title: string }> }
export type GraphView = { nodes: Array<{ id: string; kind: 'NOTE' | 'PROJECT'; label: string }>; edges: Array<{ from: string; to: string }> }
export type DocumentView = {
  source: number; path: string; ref: 'LIVE' | 'DEVELOP' | 'MAIN'; type: string; title: string
  frontmatter: Record<string, unknown>; tags: string[]
  sections: Array<{ headingPath: string[]; anchor: string; text: string }>
  links: Array<{ target: string; heading?: string | null; alias?: string | null; embed: boolean; status: string; targetPath?: string | null }>
  commit: string; lastCommit: string; lastAuthor: string; freshness: { commitsBehind: number; lastChangedAt: string }
}

export type SetupStatus = {
  required: boolean
  adminExists: boolean
  adminAuthenticated?: boolean
  missing: string[]
  vaultChosen: boolean
  sources: Record<string, 'ENV' | 'DB' | 'DEFAULT'>
}

export type SetupGitLabProject = {
  id: number
  pathWithNamespace: string
  name: string
  defaultBranch: string
  branches: string[]
  suggestedLiveBranch?: string | null
}

export type SetupGitLabProjectPage = {
  items: SetupGitLabProject[]
  hasMore: boolean
}

export type SourcesSelection = {
  vault: { path: string; mainBranch?: string } | null
  projects: Array<{
    path: string
    displayName?: string
    developBranch?: string
    liveBranch: string
    docs?: string[]
    changelog?: string
    readme?: string
    codePaths?: string[]
  }>
}

export type DocTemplate = 'SPEC' | 'TECH_DOCS' | 'CHANGE_EXPLAINER'

export type DocRunStatus = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED'

export type DocFile = {
  path: string
  content: string
  contentHash: string
  sourcePaths: string[]
}

export type DocRunSummary = {
  id: number
  sourceId: number
  projectPath: string
  template: DocTemplate
  targetFolder: string
  status: DocRunStatus
  commit: string | null
  baseRunId: number | null
  error: string | null
  maskedSecrets: number
  createdBy: number
  createdAt: string
  finishedAt: string | null
}

export type DocRunDetail = DocRunSummary & {
  files: DocFile[]
}

export type DocFileChange = {
  path: string
  kind: 'ADDED' | 'CHANGED' | 'REMOVED' | 'UNCHANGED'
  before: string | null
  after: string | null
}

export type DocDiff = {
  base: number | null
  head: number
  baseCommit: string | null
  headCommit: string | null
  codeCommits: string[]
  files: DocFileChange[]
}

export type DocPublishResponse = {
  kind: 'VAULT' | 'ZIP'
  branch: string | null
  commit: string | null
  url: string | null
}

export type AiProbeResult = {
  chatOk: boolean
  embeddingOk: boolean
  embeddingDimensions: number
  error?: string | null
}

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

export async function fetchWithCsrf(path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers)
  if (init.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json')
  const token = csrfToken()
  if (token && !['GET', 'HEAD', 'OPTIONS'].includes((init.method ?? 'GET').toUpperCase())) {
    headers.set('X-XSRF-TOKEN', decodeURIComponent(token))
  }
  return fetch(path, { ...init, headers, credentials: 'same-origin' })
}

export async function api<T>(path: keyof paths | string, init: RequestInit = {}): Promise<T> {
  const response = await fetchWithCsrf(path, init)
  if (!response.ok) {
    let problem: ApiProblem = {}
    try { problem = await response.json() as ApiProblem } catch { /* response may have no body */ }
    throw new ApiError(response.status, problem)
  }
  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}

export const apiPaths = {
  session: '/api/session',
  status: '/api/status',
  activate: '/api/account/activate',
  gitlabConnection: '/api/gitlab-connection',
  onboarding: '/api/onboarding',
  sources: '/api/me/sources',
  adminUsers: '/api/admin/users',
  vaultTree: '/api/vault/tree',
  vaultGraph: '/api/vault/graph',
  documents: '/api/documents',
  setup: '/api/setup',
  setupAdmin: '/api/setup/admin',
  setupGitLab: '/api/setup/gitlab',
  setupGitLabProjects: '/api/setup/gitlab/projects',
  setupSources: '/api/setup/sources',
  setupAiModels: '/api/setup/ai/models',
  setupAi: '/api/setup/ai',
  adminSettings: '/api/admin/settings',
  adminGitLab: '/api/admin/settings/gitlab',
  adminSources: '/api/admin/sources',
  adminGitLabProjects: '/api/admin/sources/gitlab-projects',
  docRuns: '/api/doc-runs',
} as const
