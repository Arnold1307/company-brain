import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import OwnerList from './OwnerList'

describe('OwnerList', () => {
  it('renders nothing when owners array is empty', () => {
    const { container } = render(<OwnerList owners={[]} />)
    expect(container).toBeEmptyDOMElement()
  })

  it('renders single owner with default prefix', () => {
    render(<OwnerList owners={['mweber']} />)
    expect(screen.getByText('Verantwortlich: mweber')).toBeVisible()
  })

  it('renders multiple owners joined with comma', () => {
    render(<OwnerList owners={['alice', 'bob']} />)
    expect(screen.getByText('Verantwortlich: alice, bob')).toBeVisible()
  })

  it('accepts custom prefix', () => {
    render(<OwnerList owners={['alice', 'bob']} prefix="" />)
    expect(screen.getByText('alice, bob')).toBeVisible()
  })
})
