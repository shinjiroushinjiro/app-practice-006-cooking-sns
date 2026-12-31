import { useId } from 'react'
import type { PostInput } from '../api/posts.ts'
import { BODY_MAX, DISH_MAX, remaining, type PostErrors } from '../pages/postRules.ts'
import { TextField } from './TextField.tsx'

type Props = {
  input: PostInput
  errors: PostErrors
  /** 送っている間は true */
  readOnly: boolean
  onChange: (field: keyof PostInput, value: string) => void
}

/** 料理名と感想の欄。載せる画面と直す画面で使う */
export function PostFields({ input, errors, readOnly, onChange }: Props) {
  const bodyId = useId()
  const bodyLeft = remaining(input.body, BODY_MAX)
  return (
    <>
      <TextField
        label="料理名"
        {...remaining(input.dishName, DISH_MAX)}
        name="dishName"
        value={input.dishName}
        error={errors.dishName}
        readOnly={readOnly}
        onChange={(event) => onChange('dishName', event.target.value)}
      />
      <div className="field">
        <label htmlFor={bodyId}>感想</label>
        <p id={`${bodyId}-hint`} className={bodyLeft.over ? 'field-hint over' : 'field-hint'}>
          {bodyLeft.hint}
        </p>
        <textarea
          id={bodyId}
          name="body"
          rows={6}
          placeholder="失敗した話も大歓迎です"
          aria-describedby={errors.body ? `${bodyId}-hint ${bodyId}-error` : `${bodyId}-hint`}
          aria-invalid={bodyLeft.over || errors.body !== undefined}
          value={input.body}
          readOnly={readOnly}
          onChange={(event) => onChange('body', event.target.value)}
        />
        {errors.body && (
          <p id={`${bodyId}-error`} className="error" role="alert">
            {errors.body}
          </p>
        )}
      </div>
    </>
  )
}
