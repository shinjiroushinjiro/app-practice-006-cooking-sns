import { useEffect, type RefObject } from 'react'
import { useBlocker } from 'react-router'
import { ConfirmDialog } from './ConfirmDialog.tsx'

type Props = {
  /** 書きかけがある */
  dirty: boolean
  /** 送り終わった。この後は止めない */
  done: RefObject<boolean>
  /** 送っている間と、ログインの欄を出している間は true。聞かずに、この画面に残る */
  holding: boolean
}

/** 書きかけがある時は、「やめる」もブラウザーの「戻る」も、いったん止めて確かめる */
export function LeaveConfirm({ dirty, done, holding }: Props) {
  const blocker = useBlocker(() => dirty && !done.current)

  // 隠れた画面で確認の窓を開くと、見えないまま、何も押せなくなるので、開かない
  useEffect(() => {
    if (blocker.state === 'blocked' && holding) {
      blocker.reset()
    }
  }, [blocker, holding])

  if (blocker.state !== 'blocked' || holding) {
    return null
  }
  return (
    <ConfirmDialog
      title="書きかけがあります"
      message="戻ると、書いた内容は消えます"
      confirmLabel="書きかけを消して戻る"
      cancelLabel="続けて書く"
      discards
      busy={false}
      failure={null}
      onConfirm={() => blocker.proceed()}
      onCancel={() => blocker.reset()}
    />
  )
}
