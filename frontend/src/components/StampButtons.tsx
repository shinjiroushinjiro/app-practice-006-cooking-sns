import { useState } from 'react'
import { withStamp, type Post, type PostChange } from '../api/posts.ts'
import { setStamp, type Stamp, type StampKind } from '../api/stamps.ts'

const names: Record<StampKind, string> = { cheer: '応援', like: 'いいね', yummy: 'おいしそう' }

type Props = {
  post: Post
  /** サーバーに届いた時。押した種類を、今の数に差し替える関数を渡す */
  onChanged: (postId: number, change: PostChange) => void
  /** ログインが切れた時。まだ届いていない */
  onExpired: () => void
}

/** スタンプ 3 つと数。押すとすぐに色と数を変え、届かなければ元に戻す */
export function StampButtons({ post, onChanged, onExpired }: Props) {
  const [sending, setSending] = useState<StampKind[]>([])
  const [failure, setFailure] = useState<string | null>(null)

  async function press({ kind, pressed }: Stamp) {
    // 返事を待っている間に同じ物を押しても、送らない（二度押し）
    if (sending.includes(kind)) {
      return
    }
    setFailure(null)
    setSending((before) => [...before, kind])
    const result = await setStamp(post.id, kind, !pressed)
    setSending((before) => before.filter((each) => each !== kind))
    if (result.status === 'ok') {
      // ほかの種類も同時に送っている時、古い数で上書きしないように、押した種類だけを渡す
      const changed = result.stamps.find((stamp) => stamp.kind === kind)
      if (changed) {
        onChanged(post.id, (shown) => withStamp(shown, changed))
      }
    } else if (result.status === 'logged_out') {
      onExpired()
    } else {
      setFailure(result.status === 'not_found' ? 'この投稿は消されています' : '押せませんでした')
    }
  }

  return (
    <>
      <div className="stamps" role="group" aria-label={`${post.dishName}へのスタンプ`}>
        {post.stamps.map((stamp) => {
          const waiting = sending.includes(stamp.kind)
          const pressed = waiting ? !stamp.pressed : stamp.pressed
          const count = stamp.count + (waiting ? (pressed ? 1 : -1) : 0)
          return (
            <button type="button" aria-pressed={pressed} onClick={() => press(stamp)} key={stamp.kind}>
              {names[stamp.kind]} <b>{count}</b>
            </button>
          )
        })}
      </div>
      {failure && (
        <p className="error" role="alert">
          {failure}
        </p>
      )}
    </>
  )
}
