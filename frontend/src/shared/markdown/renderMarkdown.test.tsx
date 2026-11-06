import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { renderMarkdown } from './renderMarkdown'

const html = (md: string) => renderToStaticMarkup(<>{renderMarkdown(md, (target) => `/vault?path=${encodeURIComponent(target)}`)}</>)

describe('renderMarkdown', () => {
  it('removes scripts, event handlers, and javascript links from untrusted markdown', () => {
    const output = html('<img src=x onerror=alert(1)><script>x</script>\n\n[go](javascript:alert(1))')
    expect(output).not.toMatch(/onerror|<script|javascript:/i)
  })

  it('renders aliased wikilinks through the resolver', () => {
    expect(html('[[Versand|hier]]')).toContain('hier')
    expect(html('[[Versand|hier]]')).toContain(encodeURIComponent('Versand'))
  })

  it('marks unresolved wikilinks as dead links', () => {
    const output = renderToStaticMarkup(<>{renderMarkdown('[[Unbekannt]]', () => null)}</>)
    expect(output).toContain('dead-link')
    expect(output).toContain('Unbekannt')
  })
})
