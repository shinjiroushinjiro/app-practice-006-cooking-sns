import { useEffect, useRef, type ReactNode } from 'react'
import type { Post, PostChange } from '../api/posts.ts'
import { sendView } from '../api/views.ts'
import { dateText, dateTimeText } from '../dateText.ts'
import { AuthorName } from './AuthorName.tsx'
import { Button } from './Button.tsx'
import { PhotoSlider } from './PhotoSlider.tsx'
import { PinRow } from './PinRow.tsx'
import { StampButtons } from './StampButtons.tsx'

type Props = {
  post: Post
  /** 「保存した料理」に出す時は true */
  inSaved?: boolean
  /** スタンプか、保存しているかが変わった時 */
  onChanged: (postId: number, change: PostChange) => void
  /** ログインが切れた時 */
  onExpired: () => void
  /** コメントのボタンを押した時。詳細の画面では渡さない（ボタンを出さず、時刻も見せる） */
  onOpen?: () => void
  /** 書いた人の名前を押した時。その人のページでは渡さない */
  onAuthor?: () => void
  /** 一番下に出す物（「直す」「消す」や、自分のページへのリンク） */
  foot?: ReactNode
}

export function PostCard({ post, inSaved, onChanged, onExpired, onOpen, onAuthor, foot }: Props) {
  const ref = useRef<HTMLElement>(null)

  // ほかの人の投稿が画面に映ったら、見たことを送る。ログインし直した後にも送れるように、見張りは続ける
  useEffect(() => {
    const card = ref.current
    if (post.mine || !card) return
    const observer = new IntersectionObserver((entries) => {
      if (entries.some((entry) => entry.isIntersecting)) sendView(post.id)
    })
    observer.observe(card)
    return () => observer.disconnect()
  }, [post.id, post.mine])

  return (
    <article ref={ref} className="card" id={`post-${post.id}`}>
      <div className="card-who">
        <AuthorName author={post} onOpen={onAuthor} />
        <time dateTime={post.createdAt}>{onOpen ? dateText(post.createdAt) : dateTimeText(post.createdAt)}</time>
      </div>
      {post.imageIds.length > 0 && <PhotoSlider imageIds={post.imageIds} dishName={post.dishName} />}
      <h2 className="card-dish">{post.dishName}</h2>
      <p className="card-body">{post.body}</p>
      <StampButtons post={post} onChanged={onChanged} onExpired={onExpired} />
      {/* 0 人の時は、さみしくならないように出さない */}
      {post.viewCount !== null && post.viewCount > 0 && <p className="card-views">{post.viewCount}人が見ました</p>}
      <PinRow post={post} inSaved={inSaved} onChanged={onChanged} onExpired={onExpired}>
        {onOpen && (
          <Button onClick={onOpen}>
            {post.commentCount > 0 ? `コメント ${post.commentCount}件を読む` : 'コメントを書く'}
            {/* 同じ名前のボタンが並ぶので、読み上げでは、どの料理かも伝える */}
            <span className="visually-hidden">、{post.dishName}</span>
          </Button>
        )}
      </PinRow>
      {foot}
    </article>
  )
}
