import { useEffect, useRef, useState, type InputHTMLAttributes } from 'react'
import { Icon } from './Icon'

type Props = Omit<InputHTMLAttributes<HTMLInputElement>, 'type'>

/**
 * Password field with an eye button that shows and hides the typed password (ticket #205, decision 113). Submitting
 * the form hides it again, so a shown password never stays on screen after sign-in or saving.
 */
export function PasswordInput(props: Props) {
  const [visible, setVisible] = useState(false)
  const inputRef = useRef<HTMLInputElement>(null)

  useEffect(() => {
    const form = inputRef.current?.form
    if (!form) return
    const hide = () => setVisible(false)
    form.addEventListener('submit', hide)
    return () => form.removeEventListener('submit', hide)
  }, [])

  return (
    <span className="password-field">
      <input {...props} ref={inputRef} type={visible ? 'text' : 'password'} />
      <button
        type="button"
        className="password-toggle"
        aria-label={visible ? 'Passwort verbergen' : 'Passwort anzeigen'}
        title={visible ? 'Passwort verbergen' : 'Passwort anzeigen'}
        onClick={() => setVisible(!visible)}
      >
        <Icon name={visible ? 'eye-off' : 'eye'} size={18} />
      </button>
    </span>
  )
}
