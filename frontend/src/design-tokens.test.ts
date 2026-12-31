import { describe, expect, it } from 'vitest'

/**
 * Corporate Design: Komponenten verwenden Theme-Variablen bzw. Datenfarben aus
 * tokens.css und index.css, keine harten Hex-Werte. Vorlage: ai-learning/frontend/e2e/design-tokens.spec.ts.
 * Dateien werden per import.meta.glob (Vite) gelesen, daher keine Node-Typen nötig.
 */
const ERLAUBT = new Set(['index.css', 'shared/tokens.css'])
const HEX = /#[0-9a-fA-F]{6}\b|#[0-9a-fA-F]{3}\b/g
const QUELLEN = import.meta.glob(['./**/*.{ts,tsx,css}'], { query: '?raw', import: 'default', eager: true }) as Record<string, string>

describe('Design-Tokens', () => {
  it('keine harten Hex-Farben außerhalb der Token-Dateien', () => {
    const verstoesse: string[] = []
    for (const [pfad, inhalt] of Object.entries(QUELLEN)) {
      const rel = pfad.replace(/^\.\//, '')
      if (/\.test\.(ts|tsx)$/.test(rel) || ERLAUBT.has(rel)) continue
      inhalt.split('\n').forEach((zeile, i) => {
        const treffer = zeile.match(HEX)
        if (treffer) verstoesse.push(`${rel}:${i + 1} ${treffer.join(' ')}`)
      })
    }
    expect(verstoesse).toEqual([])
  })
})
