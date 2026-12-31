import type { ReactNode } from 'react'
import type { Post } from '../api/posts.ts'
import type { Stamp } from '../api/stamps.ts'
import { dateText, dateTimeText } from '../dateText.ts'
import { AuthorName } from './AuthorName.tsx'
import { Button } from './Button.tsx'
import { PhotoSlider } from './PhotoSlider.tsx'
import { StampButtons } from './StampButtons.tsx'

type Props = {
  post: Post
  /** スタンプが変わった時 */
  onStamped: (postId: number, stamp: Stamp) => void
  /** ログインが切れた時 */
  onExpired: () => void
  /** コメントのボタンを押した時。詳細の画面では渡さない（ボタンを出さず、時刻も見せる） */
  onOpen?: () => void
  /** 書いた人の名前を押した時。その人のページでは渡さない */
  onAuthor?: () => void
  /** 一番下に出す物（「直す」「消す」や、自分のページへのリンク） */
  foot?: ReactNode
}

export function PostCard({ post, onStamped, onExpired, onOpen, onAuthor, foot }: Props) {
  return (
    <article className="card" id={`post-${post.id}`}>
      <div className="card-who">
        <AuthorName author={post} onOpen={onAuthor} />
        <time dateTime={post.createdAt}>{onOpen ? dateText(post.createdAt) : dateTimeText(post.createdAt)}</time>
      </div>
      {post.imageIds.length > 0 && <PhotoSlider imageIds={post.imageIds} dishName={post.dishName} />}
      <h2 className="card-dish">{post.dishName}</h2>
      <p className="card-body">{post.body}</p>
      <StampButtons post={post} onChanged={onStamped} onExpired={onExpired} />
      {onOpen && (
        <div className="card-open">
          <Button onClick={onOpen}>
            {post.commentCount > 0 ? `コメント ${post.commentCount}件を読む` : 'コメントを書く'}
            {/* 同じ名前のボタンが並ぶので、読み上げでは、どの料理かも伝える */}
            <span className="visually-hidden">、{post.dishName}</span>
          </Button>
        </div>
      )}
      {foot}
    </article>
  )
}
