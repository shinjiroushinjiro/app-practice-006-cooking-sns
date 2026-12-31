import { useState } from 'react'
import { deletePost, type Post } from '../api/posts.ts'
import { Button } from './Button.tsx'
import { ConfirmDialog } from './ConfirmDialog.tsx'
import { forgetLists } from './keptLists.ts'

type Props = {
  post: Post
  onEdit: () => void
  /** 消えた時。もう無かった時も呼ぶ */
  onDeleted: () => void
  /** ログインが切れた時。まだ消えていない */
  onExpired: () => void
}

/** 自分の投稿の「直す」と、確認付きの「消す」 */
export function PostActions({ post, onEdit, onDeleted, onExpired }: Props) {
  const [confirming, setConfirming] = useState(false)
  const [sending, setSending] = useState(false)
  const [failure, setFailure] = useState<string | null>(null)

  function open() {
    setFailure(null)
    setConfirming(true)
  }

  async function confirm() {
    setFailure(null)
    setSending(true)
    forgetLists()
    const result = await deletePost(post.id)
    setSending(false)
    if (result === 'failed') {
      setFailure('消せませんでした。\nもう一度お試しください')
      return
    }
    // ログインの欄を出す前に閉じる（窓が開いたままだと、欄を触れない）
    setConfirming(false)
    if (result === 'logged_out') {
      onExpired()
    } else {
      onDeleted()
    }
  }

  return (
    <>
      <div className="card-actions">
        {/* 同じ名前のボタンが並ぶので、読み上げでは、どの料理かも伝える */}
        <Button aria-label={`${post.dishName}を直す`} onClick={onEdit}>
          直す
        </Button>
        <Button look="danger" aria-label={`${post.dishName}を消す`} onClick={open}>
          消す
        </Button>
      </div>
      {confirming && (
        <ConfirmDialog
          title="この投稿を消しますか？"
          message={`「${post.dishName}」\n写真も消えます。元に戻せません`}
          confirmLabel="消す"
          discards
          busy={sending}
          failure={failure}
          onConfirm={confirm}
          onCancel={() => setConfirming(false)}
        />
      )}
    </>
  )
}
