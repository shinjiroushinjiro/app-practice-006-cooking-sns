import { useState, type ReactNode } from 'react'
import { setPin } from '../api/pins.ts'
import type { Post, PostChange } from '../api/posts.ts'
import { Button } from './Button.tsx'

type Props = {
  post: Post
  /** 「保存した料理」では true。押すと何が起きるかが分かるように、「保存をやめる」と出す */
  inSaved?: boolean
  /** サーバーに届いた時 */
  onChanged: (postId: number, change: PostChange) => void
  /** ログインが切れた時。まだ届いていない */
  onExpired: () => void
  /** 右に並べるボタン */
  children?: ReactNode
}

/** 「保存する」のボタンの行。押すとすぐに表示を変え、届かなければ元に戻す */
export function PinRow({ post, inSaved = false, onChanged, onExpired, children }: Props) {
  const [sending, setSending] = useState(false)
  const [failure, setFailure] = useState<string | null>(null)
  const pinned = sending ? !post.pinned : post.pinned

  async function press() {
    // 返事を待っている間に押しても、送らない（二度押し）
    if (sending) {
      return
    }
    const next = !post.pinned
    setFailure(null)
    setSending(true)
    const result = await setPin(post.id, next)
    setSending(false)
    if (result === 'ok') {
      onChanged(post.id, (shown) => ({ ...shown, pinned: next }))
    } else if (result === 'logged_out') {
      onExpired()
    } else if (result === 'not_found') {
      setFailure('この投稿は消されています')
    } else {
      setFailure(next ? '保存できませんでした' : '取り消せませんでした')
    }
  }

  return (
    <>
      <div className="card-open">
        {/* 文が変わるので、押した印（aria-pressed）は付けない。両方あると、読み上げで意味が二重になる */}
        <Button data-pinned={pinned && !inSaved} onClick={press}>
          {pinned ? (inSaved ? '保存をやめる' : '保存しました') : '保存する'}
          {/* 同じ名前のボタンが並ぶので、読み上げでは、どの料理かも伝える */}
          <span className="visually-hidden">、{post.dishName}</span>
        </Button>
        {children}
      </div>
      {failure && (
        <p className="error" role="alert">
          {failure}
        </p>
      )}
    </>
  )
}
