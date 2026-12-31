import { useState } from 'react'
import { deleteComment, type Comment } from '../api/comments.ts'
import { dateTimeText } from '../dateText.ts'
import { AuthorName } from './AuthorName.tsx'
import { Button } from './Button.tsx'
import { ConfirmDialog } from './ConfirmDialog.tsx'

type Props = {
  comment: Comment
  /** 消えた時。もう無かった時も呼ぶ */
  onDeleted: () => void
  /** ログインが切れた時。まだ消えていない */
  onExpired: () => void
  /** 書いた人の名前を押した時 */
  onAuthor: () => void
}

/** コメント 1 件。自分の分には、確認付きの「消す」を出す */
export function CommentItem({ comment, onDeleted, onExpired, onAuthor }: Props) {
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
    const result = await deleteComment(comment.id)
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
    <li className="comment">
      <div className="card-who">
        <AuthorName author={comment} onOpen={onAuthor} />
        <time dateTime={comment.createdAt}>{dateTimeText(comment.createdAt)}</time>
      </div>
      <p className="comment-body">{comment.body}</p>
      {comment.mine && (
        <div className="card-actions">
          <Button look="danger" onClick={open}>
            消す<span className="visually-hidden">、自分のコメント「{comment.body}」</span>
          </Button>
        </div>
      )}
      {confirming && (
        <ConfirmDialog
          title="このコメントを消しますか？"
          message={`「${comment.body}」\n元に戻せません`}
          confirmLabel="消す"
          discards
          busy={sending}
          failure={failure}
          onConfirm={confirm}
          onCancel={() => setConfirming(false)}
        />
      )}
    </li>
  )
}
