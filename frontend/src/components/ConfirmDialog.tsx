import { useEffect, useRef } from 'react'
import { Button } from './Button.tsx'

type Props = {
  title: string
  message: string
  confirmLabel: string
  cancelLabel?: string
  /** 送っている間は true。二度押しできなくする */
  busy: boolean
  failure: string | null
  onConfirm: () => void
  onCancel: () => void
}

/** 「〜しますか？」の確認の窓。開いている間は、後ろの画面を触れない。 */
export function ConfirmDialog(props: Props) {
  const { title, message, confirmLabel, cancelLabel = 'やめる', busy, failure, onConfirm, onCancel } = props
  const ref = useRef<HTMLDialogElement>(null)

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
      <Button look="primary" disabled={busy} onClick={onConfirm}>
        {busy ? '送っています…' : confirmLabel}
      </Button>
      <Button look="link" disabled={busy} onClick={onCancel}>
        {cancelLabel}
      </Button>
    </dialog>
  )
}
