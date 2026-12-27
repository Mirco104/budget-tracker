import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { useState } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { Dialog } from './Dialog'

/** Places the parts of the dialog: visible between 100 and 500, the message at its place minus what was scrolled. */
function layout(alertTop: number) {
  vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (this: Element) {
    const scrolled = document.querySelector('.dialog')?.scrollTop ?? 0
    const [top, bottom] = this.matches('.dialog')
      ? [50, 560]
      : this.matches('.dialog-top')
        ? [50, 100]
        : this.matches('.dialog-actions')
          ? [500, 560]
          : [alertTop - scrolled, alertTop - scrolled + 20]
    return { top, bottom, height: bottom - top } as DOMRect
  })
}

function Example({ atField = false }: { atField?: boolean }) {
  const [error, setError] = useState<string | null>(null)
  return (
    <Dialog title="Beispiel" onClose={() => {}}>
      <form
        onSubmit={(event) => {
          event.preventDefault()
          event.stopPropagation()
          setError('Der Name ist Pflicht.')
        }}
      >
        <input aria-label="Name" />
        {error && (
          <p className="error" role={atField ? undefined : 'alert'}>
            {error}
          </p>
        )}
        <div className="dialog-actions">
          <button type="submit">Speichern</button>
        </div>
      </form>
    </Dialog>
  )
}

afterEach(() => {
  vi.restoreAllMocks()
})

describe('Dialog', () => {
  it('scrolls to a message below the visible part, also when the same one comes again', async () => {
    layout(700)
    render(<Example />)
    const panel = screen.getByRole('dialog')

    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
    // 720 (its lower edge) must be above the buttons at 500
    await waitFor(() => expect(panel.scrollTop).toBeGreaterThanOrEqual(220))

    panel.scrollTop = 0
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
    await waitFor(() => expect(panel.scrollTop).toBeGreaterThanOrEqual(220))
  })

  it('scrolls back up to a message at a field', async () => {
    layout(150)
    render(<Example atField />)
    const panel = screen.getByRole('dialog')
    panel.scrollTop = 300
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
    // 150 - 38 = 112: just below the title at 100
    await waitFor(() => expect(panel.scrollTop).toBe(38))
  })

  it('does not move when the message is visible', async () => {
    layout(300)
    render(<Example />)
    fireEvent.click(screen.getByRole('button', { name: 'Speichern' }))
    await screen.findByRole('alert')
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(screen.getByRole('dialog').scrollTop).toBe(0)
  })
})
