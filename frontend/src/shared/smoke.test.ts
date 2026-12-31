import { describe, expect, it } from 'vitest'

describe('smoke', () => {
  it('runs the test toolchain with strict typing', () => {
    const sum = (a: number, b: number): number => a + b
    expect(sum(2, 3)).toBe(5)
  })
})
