import { useEffect, useState } from 'react'
import { withStamp, type PageResult, type Post } from '../api/posts.ts'
import type { Stamp } from '../api/stamps.ts'
import { forgetLists, keptList, listenStamps, scrollBack, spreadStamp, type ListName } from './keptLists.ts'

export type PostListState = {
  posts: Post[]
  hasMore: boolean
  state: 'loading' | 'ready' | 'failed'
  /** 続きを読む。失敗した後は、同じ所から読み直す */
  load: () => void
  /** 1 つの投稿の、1 種類のスタンプを差し替える。タブを切り替えて戻っても残るように、ここで持つ */
  changeStamp: (postId: number, stamp: Stamp) => void
}

/** 投稿を 10 件ずつ読む。開いた時に始めの 10 件を読む。詳細から戻った時は、読まずに前の続きを見せる */
export function usePostList(
  name: ListName,
  readPage: (before?: number) => Promise<PageResult>,
  onExpired: () => void,
): PostListState {
  const [kept] = useState(() => keptList(name))
  const [posts, setPosts] = useState<Post[]>(kept?.posts ?? [])
  const [hasMore, setHasMore] = useState(kept?.hasMore ?? false)
  const [state, setState] = useState<PostListState['state']>(kept ? 'ready' : 'loading')

  function apply(result: PageResult, before?: number) {
    if (result.status === 'ok') {
      setPosts((shown) => (before === undefined ? result.posts : [...shown, ...result.posts]))
      setHasMore(result.hasMore)
      setState('ready')
      return
    }
    // 見えている物は残す
    setState('failed')
    if (result.status === 'logged_out') {
      onExpired()
    }
  }

  // 開いた時に 1 回だけ読む
  useEffect(() => {
    forgetLists()
    if (kept) {
      scrollBack(kept)
      return
    }
    readPage().then((result) => apply(result))
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  function load() {
    const before = posts.at(-1)?.id
    setState('loading')
    readPage(before).then((result) => apply(result, before))
  }

  useEffect(
    () =>
      listenStamps((postId, stamp) =>
        setPosts((shown) => shown.map((post) => (post.id === postId ? withStamp(post, stamp) : post))),
      ),
    [],
  )

  return { posts, hasMore, state, load, changeStamp: spreadStamp }
}
