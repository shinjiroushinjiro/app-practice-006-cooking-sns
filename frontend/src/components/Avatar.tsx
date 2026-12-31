import { useEffect, useRef, useState } from 'react'
import { loadedIcon, readIcon } from '../api/icons.ts'
import defaultIcon from '../assets/default-icon.svg'
import { Button } from './Button.tsx'

/** その人のアイコンの住所。選んでいない人・読んでいる間・読めない時は null */
function useIcon(userId: number | undefined) {
  const [url, setUrl] = useState(() => loadedIcon(userId))

  useEffect(() => {
    if (userId === undefined) return
    let gone = false
    readIcon(userId).then((found) => {
      if (!gone) setUrl(found)
    })
    return () => {
      gone = true
    }
  }, [userId])

  return [url, () => setUrl(null)] as const
}

/** 丸いアイコン。userId は、まだ分からない間は undefined（猫の絵を出す） */
export function Avatar({ userId }: { userId: number | undefined }) {
  const [url, fail] = useIcon(userId)
  return (
    <span className="avatar" aria-hidden="true">
      {url && <img src={url} alt="" onError={fail} />}
    </span>
  )
}

/** アイコンを大きく出す窓 */
export function IconDialog({ userId, name, onClose }: { userId: number; name: string; onClose: () => void }) {
  const [url, fail] = useIcon(userId)
  const ref = useRef<HTMLDialogElement>(null)

  useEffect(() => {
    const dialog = ref.current
    dialog?.showModal()
    return () => dialog?.close()
  }, [])

  return (
    <dialog
      ref={ref}
      className="dialog icon-dialog"
      aria-label={`${name}のアイコン`}
      // Esc キーや、戻る操作で閉じた時
      onClose={() => {
        if (!ref.current?.open) onClose()
      }}
    >
      <img src={url ?? defaultIcon} alt={`${name}のアイコン`} onError={fail} />
      <Button onClick={onClose}>閉じる</Button>
    </dialog>
  )
}
