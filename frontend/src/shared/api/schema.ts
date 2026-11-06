/** Generated from the backend OpenAPI document with `npm run gen:api`. */
export interface paths {
  '/api/session': {
    get: { responses: { 200: { content: { 'application/json': components['schemas']['SessionJson'] } } } }
    post: { requestBody: { content: { 'application/json': components['schemas']['SignInRequest'] } }; responses: { 200: { content: { 'application/json': components['schemas']['SessionJson'] } } } }
    delete: { responses: { 204: { content: never } } }
  }
  '/api/status': { get: { responses: { 200: { content: { 'application/json': components['schemas']['StatusView'] } } } } }
  '/api/account/activate': { post: { requestBody: { content: { 'application/json': components['schemas']['ActivateRequest'] } }; responses: { 204: { content: never } } } }
}
export interface components {
  schemas: {
    SignInRequest: { email: string; password: string }
    ActivateRequest: { token: string; password: string }
    SessionJson: { id: number; name: string; email: string; role: string; gitlab: { state: string; username: string | null; expiresAt: string | null; canPropose: boolean }; onboarding: { completed: boolean; step: number }; sso: { displayName: string } | null }
    StatusView: { sources: Array<{ id: number; name: string; kind: 'VAULT' | 'PROJECT'; refs: Array<{ ref: 'MAIN' | 'DEVELOP' | 'LIVE'; activeCommit: string | null; lastAttemptAt: string | null; lastSuccessAt: string | null; error: string | null; warnings: string[] }> }>; notes: Array<{ source: number | null; area: string; message: string }> }
  }
}
