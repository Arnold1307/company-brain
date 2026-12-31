import ReactMarkdown from 'react-markdown'
import rehypeSanitize from 'rehype-sanitize'
import remarkGfm from 'remark-gfm'
import type { Plugin } from 'unified'
import type { Root, RootContent, Text } from 'mdast'

export type LinkResolverFn = (target: string) => string | null

function remarkWikilinks(resolve: LinkResolverFn): Plugin<[], Root> {
  return () => (tree) => {
    const visit = (node: Root | RootContent) => {
      if (!('children' in node) || !node.children) return
      const next: RootContent[] = []
      for (const child of node.children) {
        if (child.type !== 'text') {
          visit(child)
          next.push(child)
          continue
        }
        const text = child as Text
        const pattern = /\[\[([^\]]+)\]\]/g
        let cursor = 0
        let match: RegExpExecArray | null
        while ((match = pattern.exec(text.value)) !== null) {
          if (match.index > cursor) next.push({ type: 'text', value: text.value.slice(cursor, match.index) })
          const [targetPart, aliasPart] = match[1].split('|', 2)
          const target = targetPart.trim()
          const href = resolve(target)
          next.push({
            type: 'link',
            url: href ?? `#dead:${encodeURIComponent(target)}`,
            data: { hProperties: { className: href ? ['wiki-link'] : ['wiki-link', 'dead-link'], 'aria-label': href ? aliasPart?.trim() || target : `${aliasPart?.trim() || target} (nicht gefunden)` } },
            children: [{ type: 'text', value: aliasPart?.trim() || target }],
          })
          cursor = match.index + match[0].length
        }
        if (cursor === 0) next.push(child)
        else if (cursor < text.value.length) next.push({ type: 'text', value: text.value.slice(cursor) })
      }
      node.children = next as typeof node.children
    }
    visit(tree)
  }
}

export function renderMarkdown(md: string, resolve: LinkResolverFn) {
  return <div className="markdown-content"><ReactMarkdown remarkPlugins={[remarkGfm, remarkWikilinks(resolve)]} rehypePlugins={[rehypeSanitize]} components={{
    a: ({ href, children, ...props }) => href?.startsWith('#dead:')
      ? <span className="dead-link" aria-label={`${children} (nicht gefunden)`}>{children}</span>
      : <a href={href} {...props}>{children}</a>,
  }}>{md}</ReactMarkdown></div>
}
