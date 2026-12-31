import type { ComponentProps } from 'react'

type Props = ComponentProps<'button'> & {
  /** primary は一番大事なボタン（1 画面に 1 つだけ）、danger は「消す」、link は下線の文字 */
  look?: 'primary' | 'normal' | 'danger' | 'link'
}

export function Button({ look = 'normal', type = 'button', ...rest }: Props) {
  return <button type={type} className={`button button-${look}`} {...rest} />
}
