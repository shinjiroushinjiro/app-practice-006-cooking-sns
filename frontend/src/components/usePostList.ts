import { useEffect, useState } from 'react'
import { useLocation } from 'react-router'
import type { PageResult, Post, PostChange } from '../api/posts.ts'
import { forgetList, keepList, keptList, listenChanges, scrollBack, spreadChange } from './keptLists.ts'

export type PostListState = {
  posts: Post[]
  hasMore: boolean
  state: 'loading' | 'ready' | 'failed'
  /** 続きを読む。失敗した後は、同じ所から読み直す */
  load: () => void
  /** 1 つの投稿の、スタンプや保存を差し替える。タブを切り替えて戻っても残るように、ここで持つ */
  change: (postId: number, change: PostChange) => void
  /** 押した投稿からほかの画面を開く直前に呼ぶ。戻った時に、同じ場所を見せる。hiddenIds の投稿は覚えない */
  keep: (openedId: number, hiddenIds?: number[]) => void
}

/** 覚えた一覧の名前。1 つの画面に一覧が 2 つある時は、name で分ける */
export function useListKey(name = '') {
  return useLocation().key + name
}

/** 投稿を 10 件ずつ読む。開いた時に始めの 10 件を読む。開いた画面から戻った時は、読まずに前の続きを見せる */
export function usePostList(
  readPage: (before?: number) => Promise<PageResult>,
  onExpired: () => void,
  name?: string,
): PostListState {
  const key = useListKey(name)
  const [kept] = useState(() => keptList(key))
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
    if (kept) {
      forgetList(key)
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

  function keep(openedId: number, hiddenIds: number[] = []) {
    // 続きを読んでいる途中や失敗した後でも、戻った時に「もっと見る」から続けられるように、hasMore はそのまま覚える
    const shown = posts.filter((each) => !hiddenIds.includes(each.id))
    keepList(key, shown, hasMore, openedId)
  }

  useEffect(
    () =>
      listenChanges((postId, change) =>
        setPosts((shown) => shown.map((post) => (post.id === postId ? change(post) : post))),
      ),
    [],
  )

  return { posts, hasMore, state, load, change: spreadChange, keep }
}
