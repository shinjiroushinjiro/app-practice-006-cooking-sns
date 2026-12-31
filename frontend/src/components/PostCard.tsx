import type { Post } from '../api/posts.ts'
import { Button } from './Button.tsx'
import { PhotoSlider } from './PhotoSlider.tsx'

const yearFormat = new Intl.DateTimeFormat('ja-JP', { timeZone: 'Asia/Tokyo', year: 'numeric' })
const dayFormat = new Intl.DateTimeFormat('ja-JP', { timeZone: 'Asia/Tokyo', month: 'long', day: 'numeric' })

/** 日本時間の「12月29日」。今年ではない時は年も付ける */
function dateText(createdAt: string) {
  const date = new Date(createdAt)
  const year = yearFormat.format(date)
  return year === yearFormat.format(new Date()) ? dayFormat.format(date) : year + dayFormat.format(date)
}

type Props = {
  post: Post
  /** 「直す」を押した時。無い時は、ボタンを出さない */
  onEdit?: () => void
}

export function PostCard({ post, onEdit }: Props) {
  return (
    <article className="card">
      <div className="card-who">
        <span className="avatar" aria-hidden="true" />
        <span className="card-name">{post.authorName}</span>
        <time dateTime={post.createdAt}>{dateText(post.createdAt)}</time>
      </div>
      {post.imageIds.length > 0 && <PhotoSlider imageIds={post.imageIds} dishName={post.dishName} />}
      <h2 className="card-dish">{post.dishName}</h2>
      <p className="card-body">{post.body}</p>
      {onEdit && (
        <div className="card-edit">
          {/* 同じ名前のボタンが並ぶので、読み上げでは、どの料理かも伝える */}
          <Button aria-label={`${post.dishName}を直す`} onClick={onEdit}>
            直す
          </Button>
        </div>
      )}
    </article>
  )
}
