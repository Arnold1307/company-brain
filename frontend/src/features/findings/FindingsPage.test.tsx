import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import FindingsPage from './FindingsPage'

const { apiMock } = vi.hoisted(() => ({ apiMock: vi.fn(async () => ({ items: [] })) }))
vi.mock('../../shared/api/client', () => ({ api: apiMock }))

describe('FindingsPage', () => {
  it('filters new findings separately from the backlog', async () => {
    apiMock.mockClear()
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(<QueryClientProvider client={client}><MemoryRouter initialEntries={['/findings']}><Routes><Route path="/findings" element={<FindingsPage />} /></Routes></MemoryRouter></QueryClientProvider>)
    expect(await screen.findByText('Keine neuen Befunde')).toBeVisible()
    fireEvent.click(screen.getByRole('button', { name: 'Bestand' }))
    expect(await screen.findByText('Keine bestehenden Befunde')).toBeVisible()
    expect(apiMock).toHaveBeenLastCalledWith('/api/findings?origin=BESTAND&size=100')
    fireEvent.click(screen.getByRole('button', { name: 'Meine Befunde' }))
    await screen.findByText('Keine bestehenden Befunde')
    expect(apiMock).toHaveBeenLastCalledWith('/api/findings?origin=BESTAND&owner=me&size=100')
  })
})
