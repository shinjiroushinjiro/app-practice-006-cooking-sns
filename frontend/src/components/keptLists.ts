import type { Post } from '../api/posts.ts'

/** 一覧と自分のページ */
export type ListName = 'all' | 'mine'

export type KeptList = {
  posts: Post[]
  hasMore: boolean
  /** 詳細を開いた投稿と、その時の画面の上からの位置 */
  openedId: number
  top: number
  /** 開いた投稿が消されていた時に使う、画面の位置 */
  scrollY: number
}

// 詳細を開いている間だけ、元の一覧を覚える。戻った時に、読み直さずに同じ場所を見せるため
const kept = new Map<ListName, KeptList>()

/** 詳細を開く直前に呼ぶ */
export function keepList(name: ListName, posts: Post[], hasMore: boolean, openedId: number) {
  const top = document.getElementById(`post-${openedId}`)?.getBoundingClientRect().top ?? 0
  kept.set(name, { posts, hasMore, openedId, top, scrollY: window.scrollY })
}

export function keptList(name: ListName) {
  return kept.get(name)
}

/** 覚えた物を捨てる。名前を渡さない時は全部（ログインした人が変わった時） */
export function forgetList(name?: ListName) {
  if (name) {
    kept.delete(name)
  } else {
    kept.clear()
  }
}

/** 詳細で変わったスタンプとコメントの件数を、覚えた一覧にも入れる */
export function updateKept(post: Post) {
  replace((posts) => posts.map((each) => (each.id === post.id ? post : each)))
}

/** 詳細を開いたら消されていた投稿を、覚えた一覧からも除く */
export function removeKept(postId: number) {
  replace((posts) => posts.filter((each) => each.id !== postId))
}

function replace(change: (posts: Post[]) => Post[]) {
  for (const [name, list] of kept) {
    kept.set(name, { ...list, posts: change(list.posts) })
  }
}

/** 詳細を開いた投稿を、開く前と同じ高さに戻す */
export function scrollBack({ openedId, top, scrollY }: KeptList) {
  const card = document.getElementById(`post-${openedId}`)
  if (card) {
    window.scrollBy(0, card.getBoundingClientRect().top - top)
  } else {
    window.scrollTo(0, scrollY)
  }
}
