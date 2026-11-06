import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import KnowledgeStream from './KnowledgeStream'

describe('KnowledgeStream', () => {
  it('makes each point keyboard accessible and routes to its detail', async () => {
    render(<MemoryRouter><KnowledgeStream changes={[{ id: 8, source: 2, text: 'API erweitert', occurredAt: new Date().toISOString(), stage: 'NOT_LIVE', kind: 'CHANGED' }]} projects={[{ id: 2, name: 'Shop Backend', liveMergeRequestOpen: false, readmeFreshness: 0 }]} /></MemoryRouter>)
    const point = screen.getAllByRole('link', { name: /API erweitert/ })[0]
    expect(point).toBeVisible()
    point.focus()
    expect(document.activeElement).toBe(point)
    expect(point).toHaveAttribute('href', '/projects/2?tab=changes&change=8')
  })
})
