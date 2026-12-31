import { Button } from './Button.tsx'
import { PostCard } from './PostCard.tsx'
import type { PostListState } from './usePostList.ts'

/** 投稿の一覧と、その下の「もっと見る」や知らせ */
export function PostList({ posts, hasMore, state, load }: PostListState) {
  return (
    <>
      {posts.map((post) => (
        <PostCard post={post} key={post.id} />
      ))}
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
        {state === 'ready' && posts.length === 0 && <p>まだ投稿はありません</p>}
        {state === 'ready' && hasMore && <Button onClick={load}>前の投稿をもっと見る</Button>}
        {state === 'ready' && !hasMore && posts.length > 0 && <p>ここまでです</p>}
      </div>
    </>
  )
}
