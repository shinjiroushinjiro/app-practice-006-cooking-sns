import type { ReactNode } from 'react'
import type { Post } from '../api/posts.ts'
import { Button } from './Button.tsx'
import { PostCard } from './PostCard.tsx'
import type { PostListState } from './usePostList.ts'

type Props = PostListState & {
  /** ログインが切れた時 */
  onExpired: () => void
  /** コメントのボタンを押した時 */
  onOpen: (post: Post) => void
  /** 書いた人の名前を押した時。その人のページでは渡さない */
  onAuthor?: (post: Post) => void
  /** 投稿ごとに、一番下に出す物 */
  foot?: (post: Post) => ReactNode
  /** この画面で消した投稿の番号。同じ場所に「消しました」と出す */
  deletedIds?: number[]
  /** 1 件も無い時の文。空なら出さない */
  emptyText?: string
  /** 「保存した料理」の時は true */
  inSaved?: boolean
}

/** 投稿の一覧と、その下の「もっと見る」や知らせ */
export function PostList(props: Props) {
  const { posts, hasMore, state, load, change, onExpired, onOpen, onAuthor, foot, deletedIds = [] } = props
  const { emptyText = 'まだ投稿はありません', inSaved } = props
  return (
    <>
      {posts.map((post) =>
        deletedIds.includes(post.id) ? (
          <p className="card card-posted" id={`deleted-${post.id}`} tabIndex={-1} key={post.id}>
            「{post.dishName}」を消しました
          </p>
        ) : (
          <PostCard
            post={post}
            inSaved={inSaved}
            onChanged={change}
            onExpired={onExpired}
            onOpen={() => onOpen(post)}
            onAuthor={onAuthor && (() => onAuthor(post))}
            foot={foot?.(post)}
            key={post.id}
          />
        ),
      )}
      <div className="home-end">
        {state === 'loading' && <p role="status">読み込んでいます…</p>}
        {state === 'failed' && (
          <>
            <p className="error" role="alert">
              読み込めませんでした
            </p>
            <Button onClick={load}>もう一度</Button>
          </>
        )}
        {state === 'ready' && posts.length === 0 && emptyText && <p role="status">{emptyText}</p>}
        {state === 'ready' && hasMore && <Button onClick={load}>前の投稿をもっと見る</Button>}
        {state === 'ready' && !hasMore && posts.length > 0 && <p>ここまでです</p>}
      </div>
    </>
  )
}
