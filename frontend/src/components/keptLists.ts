import { withStamp, type Post } from '../api/posts.ts'
import type { Stamp } from '../api/stamps.ts'

export type KeptList = {
  posts: Post[]
  hasMore: boolean
  /** 押した投稿と、その時の画面の上からの位置 */
  openedId: number
  top: number
  /** 押した投稿が消されていた時に使う、画面の位置 */
  scrollY: number
}

// 詳細や人のページを開いている間、元の一覧を覚える。戻った時に、読み直さずに同じ場所を見せるため。
// 一覧 → 人のページ → 詳細のように深く進めるので、ブラウザーの履歴 1 つごと（location.key）に分ける
const kept = new Map<string, KeptList>()

/** 一覧からほかの画面を開く直前に呼ぶ */
export function keepList(key: string, posts: Post[], hasMore: boolean, openedId: number) {
  const top = document.getElementById(`post-${openedId}`)?.getBoundingClientRect().top ?? 0
  kept.set(key, { posts, hasMore, openedId, top, scrollY: window.scrollY })
}

export function keptList(key: string) {
  return kept.get(key)
}

/** 戻って使い終わった分を捨てる */
export function forgetList(key: string) {
  kept.delete(key)
}

/**
 * 全部捨てて、戻った時に読み直させる（古い内容を見せないため）。ログインした時と、自分の投稿や名前を変える時に呼ぶ。
 * 返事が届かなくても変わっていることがあるので、変える時は、結果を待たずに送る前に呼ぶ
 */
export function forgetLists() {
  kept.clear()
}

type StampListener = (postId: number, stamp: Stamp) => void
const listeners = new Set<StampListener>()

/** 今出ている一覧が、スタンプの知らせを受け取る。返す関数でやめる */
export function listenStamps(listener: StampListener) {
  listeners.add(listener)
  return () => {
    listeners.delete(listener)
  }
}

/** 届いたスタンプを、覚えた一覧と、今出ている一覧に入れる。返事の前に、一覧と詳細を行き来することがあるため */
export function spreadStamp(postId: number, stamp: Stamp) {
  replace((posts) => posts.map((each) => (each.id === postId ? withStamp(each, stamp) : each)))
  listeners.forEach((listener) => listener(postId, stamp))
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
  for (const [key, list] of kept) {
    kept.set(key, {...list, posts: change(list.posts) })
  }
}

/** 押した投稿を、押す前と同じ高さに戻す */
export function scrollBack({ openedId, top, scrollY }: KeptList) {
  const card = document.getElementById(`post-${openedId}`)
  if (card) {
    window.scrollBy(0, card.getBoundingClientRect().top - top)
  } else {
    window.scrollTo(0, scrollY)
  }
}
