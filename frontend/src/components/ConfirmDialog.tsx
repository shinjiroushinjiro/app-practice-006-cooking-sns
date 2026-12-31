import { useEffect, useRef } from 'react'
import { Button } from './Button.tsx'

type Props = {
  title: string
  message: string
  confirmLabel: string
  cancelLabel?: string
  /** 書いた物が消える時は true。残す方を上の大事なボタンにして、最初に選ばれるようにする */
  discards?: boolean
  /** 送っている間は true。二度押しできなくする */
  busy: boolean
  failure: string | null
  onConfirm: () => void
  onCancel: () => void
}

/** 「〜しますか？」の確認の窓。開いている間は、後ろの画面を触れない。 */
export function ConfirmDialog(props: Props) {
  const { title, message, confirmLabel, cancelLabel = 'やめる', discards = false, busy, failure, onConfirm, onCancel } =
    props
  const ref = useRef<HTMLDialogElement>(null)

  const confirm = (
    <Button look={discards ? 'danger' : 'primary'} disabled={busy} onClick={onConfirm}>
      {busy ? '送っています…' : confirmLabel}
    </Button>
  )
  const cancel = (
    <Button look={discards ? 'primary' : 'link'} disabled={busy} onClick={onCancel}>
      {cancelLabel}
    </Button>
  )

  useEffect(() => {
    const dialog = ref.current
    dialog?.showModal()
    return () => dialog?.close()
  }, [])

  return (
    <dialog
      ref={ref}
      className="dialog"
      aria-labelledby="dialog-title"
      // Esc キーで閉じた時も、「やめる」と同じにする
      onCancel={(event) => {
        event.preventDefault()
        if (!busy) onCancel()
      }}
      // 戻る操作や Esc を続けて行うと、上の指示が効かずに閉じることがある
      onClose={() => {
        const dialog = ref.current
        if (!dialog || dialog.open) return
        if (busy) dialog.showModal()
        else onCancel()
      }}
    >
      <h2 id="dialog-title">{title}</h2>
      <p>{message}</p>
      {failure && (
        <p className="error" role="alert">
          {failure}
        </p>
      )}
      {discards ? cancel : confirm}
      {discards ? confirm : cancel}
    </dialog>
  )
}
