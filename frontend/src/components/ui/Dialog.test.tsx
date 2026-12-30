import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { useState } from 'react'
import { expect, it, vi } from 'vitest'
import { Dialog } from './Dialog'

function Saving({ onClose, fail }: { onClose: () => void; fail: Promise<void> }) {
  return (
    <Dialog title="Kauf" onClose={onClose}>
      <Form fail={fail} />
    </Dialog>
  )
}

/** The state is below the dialog, so the dialog itself does not render again. */
function Form({ fail }: { fail: Promise<void> }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(false)
  async function save() {
    setBusy(true)
    await fail
    setBusy(false)
    setError(true)
  }
  return (
    <>
      <input aria-label="Name" />
      {error && <p role="alert">Das hat nicht geklappt.</p>}
      <button type="button" disabled={busy} onClick={() => void save()}>
        Speichern
      </button>
    </>
  )
}

it('keeps the focus while saving and gives it back to the button after an error', async () => {
  const onClose = vi.fn()
  let answer = () => {}
  render(<Saving onClose={onClose} fail={new Promise<void>((resolve) => (answer = resolve))} />)
  const button = screen.getByRole('button', { name: 'Speichern' })
  button.focus()
  fireEvent.click(button)

  await waitFor(() => expect(screen.getByRole('dialog')).toHaveFocus())
  answer()
  await screen.findByRole('alert')
  await waitFor(() => expect(button).toHaveFocus())
  fireEvent.keyDown(document.activeElement!, { key: 'Escape' })
  expect(onClose).toHaveBeenCalledTimes(1)
})

it('leaves the focus where the user put it', async () => {
  let answer = () => {}
  render(<Saving onClose={() => {}} fail={new Promise<void>((resolve) => (answer = resolve))} />)
  const button = screen.getByRole('button', { name: 'Speichern' })
  button.focus()
  fireEvent.click(button)
  await waitFor(() => expect(screen.getByRole('dialog')).toHaveFocus())
  screen.getByLabelText('Name').focus()
  answer()
  await screen.findByRole('alert')
  expect(screen.getByLabelText('Name')).toHaveFocus()
})
