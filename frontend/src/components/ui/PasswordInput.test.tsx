import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { PasswordInput } from './PasswordInput'

function renderField() {
  render(
    <form aria-label="Formular" onSubmit={(e) => e.preventDefault()}>
      <label>
        Passwort
        <PasswordInput defaultValue="geheim" />
      </label>
      <button type="submit">Speichern</button>
    </form>,
  )
}

describe('PasswordInput', () => {
  it('starts hidden and toggles between showing and hiding the password', () => {
    renderField()
    const field = screen.getByLabelText('Passwort')
    expect(field).toHaveAttribute('type', 'password')

    fireEvent.click(screen.getByRole('button', { name: 'Passwort anzeigen' }))
    expect(field).toHaveAttribute('type', 'text')
    expect(field).toHaveValue('geheim')

    fireEvent.click(screen.getByRole('button', { name: 'Passwort verbergen' }))
    expect(field).toHaveAttribute('type', 'password')
  })

  it('is a real button, so the keyboard reaches it', () => {
    renderField()
    const toggle = screen.getByRole('button', { name: 'Passwort anzeigen' })
    expect(toggle.tagName).toBe('BUTTON')
    expect(toggle).toHaveAttribute('type', 'button')
  })

  it('hides the password again when the form is submitted', () => {
    renderField()
    fireEvent.click(screen.getByRole('button', { name: 'Passwort anzeigen' }))
    expect(screen.getByLabelText('Passwort')).toHaveAttribute('type', 'text')

    fireEvent.submit(screen.getByRole('form', { name: 'Formular' }))
    expect(screen.getByLabelText('Passwort')).toHaveAttribute('type', 'password')
    expect(screen.getByRole('button', { name: 'Passwort anzeigen' })).toBeInTheDocument()
  })
})
