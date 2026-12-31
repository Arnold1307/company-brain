import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import WikiPage from './WikiPage'

describe('WikiPage', () => {
  it('resolves a reference and presents the commit context before the document', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify({
      ref: 'demo/wiki/guide.md',
      projectId: 7,
      projectPath: 'demo',
      page: 'wiki/guide.md',
      anchor: null,
      sha: 'a'.repeat(40),
      latestSha: 'b'.repeat(40),
      content: '# Getting started\n\nA useful guide.',
      changedSince: true,
    }), { status: 200, headers: { 'Content-Type': 'application/json' } })))

    render(<WikiPage />)
    const reference = screen.getByRole('textbox', { name: /Wiki-Referenz/ })
    fireEvent.change(reference, { target: { value: 'demo/wiki/guide.md' } })
    fireEvent.click(screen.getByRole('button', { name: 'Referenz öffnen' }))

    expect(await screen.findByRole('article', { name: 'Aufgelöste Wiki-Referenz' })).toBeVisible()
    expect(screen.getByRole('heading', { name: /demo.*wiki\/guide\.md/ })).toBeVisible()
    expect(screen.getByText('Geändert', { selector: 'span' })).toBeVisible()
    expect(screen.getByText('Getting started')).toBeVisible()
    expect(fetch).toHaveBeenCalledWith('/api/ref?ref=demo%2Fwiki%2Fguide.md', expect.anything())
  })

  it('shows an actionable error when a reference cannot be resolved', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{}', { status: 404 })))

    render(<WikiPage />)
    fireEvent.change(screen.getByRole('textbox', { name: /Wiki-Referenz/ }), { target: { value: 'missing/wiki/page.md' } })
    fireEvent.click(screen.getByRole('button', { name: 'Referenz öffnen' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Prüfe den Projektpfad, den Commit und deine Quellenfreigabe.')
  })
})
