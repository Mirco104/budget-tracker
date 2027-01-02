import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { PriceField } from './PriceField'

describe('the field for the current price (R122)', () => {
  it('says that it is optional and what it is for', () => {
    render(<PriceField><input /></PriceField>)
    expect(screen.getByText('Aktueller Kurs (optional)')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Erklärung: Aktueller Kurs' }))
    expect(screen.getByRole('tooltip')).toHaveTextContent('Daraus rechnet die App den aktuellen Wert und den Gewinn.')
  })

  it('is not optional when the app fetches the price', () => {
    render(<PriceField automatic><input /></PriceField>)
    expect(screen.getByText('Aktueller Kurs, automatisch')).toBeInTheDocument()
  })
})
