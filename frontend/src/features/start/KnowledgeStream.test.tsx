import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import KnowledgeStream from './KnowledgeStream'

function Where() {
  const location = useLocation()
  return <p data-testid="where">{location.pathname}{location.search}{location.hash}</p>
}

const now = new Date('2026-11-04T12:00:00Z')
const changes = [{ id: 8, source: 2, text: 'API erweitert', occurredAt: '2026-11-03T00:00:00Z', stage: 'NOT_LIVE' as const, kind: 'CHANGELOG' }]
const projects = [{ id: 2, name: 'Shop Backend', liveMergeRequestOpen: false, readmeFreshness: 0 }]

function mount(findings: Array<{ id: number; source: number; type: 'WIDERSPRUCH'; stage: string; status: string }> = []) {
  return render(<MemoryRouter initialEntries={['/']}><Routes>
    <Route path="/" element={<KnowledgeStream changes={changes} projects={projects} findings={findings} now={now} />} />
    <Route path="*" element={<Where />} />
  </Routes></MemoryRouter>)
}

describe('KnowledgeStream', () => {
  it('reaches each point with Tab and opens its detail with Enter', async () => {
    const user = userEvent.setup()
    mount()
    expect(screen.getByRole('region', { name: /Wissensstrom/ })).toBeVisible()
    await user.tab()
    await user.tab()
    const point = screen.getByRole('link', { name: /API erweitert/ })
    expect(point).toHaveFocus()
    await user.keyboard('{Enter}')
    expect(screen.getByTestId('where')).toHaveTextContent('/changes#change-8')
  })

  it('renders exactly one focusable link per point', () => {
    mount()
    expect(screen.getAllByRole('link', { name: /API erweitert/ })).toHaveLength(1)
  })

  it('shows documentation findings as arcs that link to the finding', async () => {
    const user = userEvent.setup()
    mount([{ id: 7, source: 2, type: 'WIDERSPRUCH', stage: 'NOT_LIVE', status: 'OFFEN' }])
    await user.click(screen.getByRole('link', { name: /Widerspruch/ }))
    expect(screen.getByTestId('where')).toHaveTextContent('/findings/7')
  })
})
