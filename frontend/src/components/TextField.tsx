import { useId, type ComponentProps } from 'react'

type Props = ComponentProps<'input'> & {
  label: string
  /** 入力の決まり。間違える前に分かるように、いつも出しておく */
  hint: string
  /** 文字が多すぎる時は true。hint をエラーの見た目にする */
  over?: boolean
  error?: string
}

export function TextField({ label, hint, over = false, error, ...rest }: Props) {
  const id = useId()
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <p id={`${id}-hint`} className={over ? 'field-hint over' : 'field-hint'}>
        {hint}
      </p>
      <input
        id={id}
        aria-describedby={error ? `${id}-hint ${id}-error` : `${id}-hint`}
        aria-invalid={over || error !== undefined}
        {...rest}
      />
      {error && (
        <p id={`${id}-error`} className="error" role="alert">
          {error}
        </p>
      )}
    </div>
  )
}
