import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import Logo from './Logo'

describe('Logo', () => {
  it('has an accessible name and uses the dark variant asset', () => {
    render(<Logo variant="dark" />)
    expect(screen.getByRole('img', { name: 'Open Brain' })).toHaveAttribute('src', '/brand/logo-mark-dark.svg')
  })
})
