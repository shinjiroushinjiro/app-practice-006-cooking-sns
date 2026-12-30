import { useRef, type ChangeEvent } from 'react'

export const MAX_PHOTOS = 4

export type PickedPhoto = { blob: Blob; url: string }

type Props = {
  photos: PickedPhoto[]
  error: string
  disabled: boolean
  onPick: (files: File[]) => void
  onRemove: (photo: PickedPhoto) => void
}

/** 写真を選ぶ欄。選んだ写真と「外す」、残りの枚数を出す */
export function PhotoPicker({ photos, error, disabled, onPick, onRemove }: Props) {
  const inputRef = useRef<HTMLInputElement>(null)

  function change(event: ChangeEvent<HTMLInputElement>) {
    onPick([...(event.target.files ?? [])])
    // 同じ写真を、もう一度選べるようにする
    event.target.value = ''
  }

  return (
    <div className="pics-field">
      <ul className="pics">
        {photos.map((photo, at) => (
          <li key={photo.url}>
            <img src={photo.url} alt={`選んだ写真 ${at + 1}`} />
            <button type="button" className="pic-remove" disabled={disabled} onClick={() => onRemove(photo)}>
              外す
            </button>
          </li>
        ))}
        {photos.length < MAX_PHOTOS && (
          <li>
            <button type="button" className="pic-add" disabled={disabled} onClick={() => inputRef.current?.click()}>
              写真を
              <br />
              選ぶ
            </button>
          </li>
        )}
      </ul>
      <input ref={inputRef} type="file" accept="image/jpeg,image/png" multiple hidden onChange={change} />
      <p className="field-hint">あと {MAX_PHOTOS - photos.length} 枚選べます</p>
      {error && (
        <p className="error pics-error" role="alert">
          {error}
        </p>
      )}
    </div>
  )
}
