import { useEffect, useState } from 'react'
import type { PageResult, Post } from '../api/posts.ts'

export type PostListState = {
  posts: Post[]
  hasMore: boolean
  state: 'loading' | 'ready' | 'failed'
  /** 続きを読む。失敗した後は、同じ所から読み直す */
  load: () => void
}

/** 投稿を 10 件ずつ読む。開いた時に、始めの 10 件を読む */
export function usePostList(
  readPage: (before?: number) => Promise<PageResult>,
  onExpired: () => void,
): PostListState {
  const [posts, setPosts] = useState<Post[]>([])
  const [hasMore, setHasMore] = useState(false)
  const [state, setState] = useState<PostListState['state']>('loading')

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
    readPage().then((result) => apply(result))
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  function load() {
    const before = posts.at(-1)?.id
    setState('loading')
    readPage(before).then((result) => apply(result, before))
  }

  return { posts, hasMore, state, load }
}
