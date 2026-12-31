import { searchPosts } from '../api/posts.ts'
import type { Me } from '../api/users.ts'
import type { Author } from '../components/AuthorName.tsx'
import { HomeBar } from '../components/HomeBar.tsx'
import { PostList } from '../components/PostList.tsx'
import { SearchBox } from '../components/SearchBox.tsx'
import { usePostList } from '../components/usePostList.ts'
import { useReadMe } from '../components/useReadMe.ts'

type Props = {
  /** 掲載して戻ってきた時は true。「掲載しました」を出す */
  posted: boolean
  /** 探している言葉。探していない時は空 */
  word: string
  onSearch: (word: string) => void
  /** 自分のこと。まだ読めていない時は null。探すたびに消えないように、外で覚える */
  me: Me | null
  onMe: (me: Me) => void
  /** 「お知らせ」を押した時 */
  onNews: () => void
  /**
   * 「写真を載せる」を押した時。今の一番新しい投稿の番号を渡す（投稿できたかを確かめるため）。
   * 探した結果からは分からないので、undefined
   */
  onCompose: (newestId?: number) => void
  /** 右上のアイコンか、自分の投稿の「直す・消すは自分のページで」を押した時 */
  onMyPage: () => void
  /** 投稿の詳細を開く時 */
  onOpen: (id: number) => void
  /** 書いた人のページを開く時 */
  onAuthor: (author: Author) => void
  /** ログインが切れた時 */
  onExpired: () => void
}

/** みんなの一覧 */
export function HomePage(props: Props) {
  const { posted, word, onSearch, me, onMe, onNews, onCompose, onMyPage, onOpen, onAuthor, onExpired } = props
  const list = usePostList((before) => searchPosts(word, before), onExpired)
  const readMeAgain = useReadMe(me, onMe)

  function load() {
    list.load()
    readMeAgain()
  }

  return (
    <main className="home">
      <HomeBar
        tab="all"
        me={me}
        onTab={() => {
          // 戻った時に、同じ続きと同じ場所を見せる。押した投稿は無いので 0（画面の位置で戻す）
          if (list.posts.length > 0) list.keep(0)
          onNews()
        }}
        onMyPage={onMyPage}
      />
      <h1 className="visually-hidden">みんな</h1>
      <SearchBox word={word} onSearch={onSearch} />
      {word && (
        <div className="find-result">
          <p>「{word}」を探した結果</p>
          {/* 戻る文字より先に読めるように、一覧の下ではなく、ここに出す */}
          {list.state === 'ready' && list.posts.length === 0 && <p role="status">見つかりませんでした</p>}
          <button type="button" onClick={() => onSearch('')}>
            みんなの一覧に戻る
          </button>
        </div>
      )}
      {posted && !word && (
        <p className="card card-posted" role="status">
          掲載しました
        </p>
      )}
      <PostList
        {...list}
        load={load}
        emptyText={word ? '' : undefined}
        onExpired={onExpired}
        onOpen={(post) => {
          list.keep(post.id)
          onOpen(post.id)
        }}
        onAuthor={(post) => {
          list.keep(post.id)
          onAuthor(post)
        }}
        // 押し間違いを防ぐため、直す・消すは、ここではできない
        foot={(post) =>
          post.mine && (
            <button type="button" className="card-tomy" onClick={onMyPage}>
              直す・消すは自分のページで<span aria-hidden="true"> ›</span>
            </button>
          )
        }
      />

      <div className="home-foot">
        <button type="button" className="compose-open" onClick={() => onCompose(word ? undefined : (list.posts[0]?.id ?? 0))}>
          写真を載せる
        </button>
      </div>
    </main>
  )
}
