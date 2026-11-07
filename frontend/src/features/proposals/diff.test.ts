import { describe, expect, it } from 'vitest'
import { computeLineDiff, formatLineDiff } from './diff'

describe('diff', () => {
  it('computes line-level diff lines correctly', () => {
    const original = 'first\nsecond'
    const updated = 'first\nsecond edited'
    const diff = computeLineDiff(original, updated)
    expect(diff).toEqual([
      { type: 'unchanged', line: 'first' },
      { type: 'deleted', line: 'second' },
      { type: 'added', line: 'second edited' },
    ])
  })

  it('formats single modified line keeping surrounding unchanged lines', () => {
    const original = 'first\nsecond\nthird'
    const updated = 'first\nsecond changed\nthird'
    const diff = formatLineDiff(original, updated)
    expect(diff).toBe('  first\n- second\n+ second changed\n  third')
  })

  it('formats whole file addition when original is empty', () => {
    const updated = 'hello\nworld'
    const diff = formatLineDiff('', updated)
    expect(diff).toBe('+ hello\n+ world')
  })

  it('formats deletions correctly', () => {
    const original = 'first\nsecond\nthird'
    const updated = 'first\nthird'
    const diff = formatLineDiff(original, updated)
    expect(diff).toBe('  first\n- second\n  third')
  })
})
