import type { ReactNode } from 'react'
import type { Post } from '../api/posts.ts'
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
  /** 感想の下に出す物（「直す」「消す」や、自分のページへのリンク） */
  foot?: ReactNode
}

export function PostCard({ post, foot }: Props) {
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
      {foot}
    </article>
  )
}
