import { useRef, type ChangeEvent } from 'react'
import { Avatar } from './Avatar.tsx'
import { Button } from './Button.tsx'

type Props = {
  userId: number
  /** 選んだ写真の住所。選んでいない時は null（今のアイコンを出す） */
  picked: string | null
  error: string
  disabled: boolean
  onPick: (file: File) => void
}

/** アイコンを選ぶ欄。選ぶと、保存する前に、丸くした見え方を確かめられる */
export function IconPicker({ userId, picked, error, disabled, onPick }: Props) {
  const inputRef = useRef<HTMLInputElement>(null)

  function change(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0]
    if (file) onPick(file)
    // 同じ写真を、もう一度選べるようにする
    event.target.value = ''
  }

  return (
    <>
      <div className="icon-field">
        {picked ? (
          <span className="avatar">
            <img src={picked} alt="選んだアイコン" />
          </span>
        ) : (
          <Avatar userId={userId} />
        )}
        <Button disabled={disabled} onClick={() => inputRef.current?.click()}>
          アイコンを選ぶ
        </Button>
        <input ref={inputRef} type="file" accept="image/jpeg,image/png" hidden onChange={change} />
      </div>
      {error && (
        <p className="error icon-error" role="alert">
          {error}
        </p>
      )}
    </>
  )
}
