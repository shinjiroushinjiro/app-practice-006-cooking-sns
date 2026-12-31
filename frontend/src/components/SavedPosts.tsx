import { getPinnedPosts, type Post } from '../api/posts.ts'
import type { Author } from './AuthorName.tsx'
import { PostList } from './PostList.tsx'
import { usePostList } from './usePostList.ts'

type Props = {
  /** 投稿の詳細を開く時 */
  onOpen: (id: number) => void
  /** ほかの人のページを開く時 */
  onAuthor: (author: Author) => void
  /** 自分の投稿の、自分の名前を押した時 */
  onMine: () => void
  /** ログインが切れた時 */
  onExpired: () => void
}

/** 自分のページの「保存した料理」。開くたびに読み直すので、保存をやめた投稿は、次に開くと出ない */
export function SavedPosts({ onOpen, onAuthor, onMine, onExpired }: Props) {
  const list = usePostList(getPinnedPosts, onExpired, 'saved')

  function openAuthor(post: Post) {
    if (post.mine) {
      onMine()
      return
    }
    list.keep(post.id)
    onAuthor(post)
  }

  return (
    <PostList
      {...list}
      inSaved
      emptyText="保存した料理はまだありません"
      onExpired={onExpired}
      onOpen={(post) => {
        list.keep(post.id)
        onOpen(post.id)
      }}
      onAuthor={openAuthor}
    />
  )
}
