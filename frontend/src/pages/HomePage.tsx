import { useEffect, useState } from 'react'
import { getMyName, getPosts, type PageResult, type Post } from '../api/posts.ts'
import { Button } from '../components/Button.tsx'
import { LogoutButton } from '../components/LogoutButton.tsx'
import { PostCard } from '../components/PostCard.tsx'

type Props = {
  /** 掲載して戻ってきた時は true。「掲載しました」を出す */
  posted: boolean
  /** 「写真を載せる」を押した時。今の一番新しい投稿の番号を渡す（投稿できたかを確かめるため） */
  onCompose: (newestId: number) => void
  /** ログインが切れた時 */
  onExpired: () => void
  onLoggedOut: () => void
}

/** 中身ができるまでの、お知らせの見本 */
const sampleNotices = [
  '（見本）1 月の料理教室は、第 2 土曜日です',
  '（見本）エプロンと手ふきを持ってきてください',
  '（見本）教室の写真を載せる時は、写る人に聞いてください',
]

/** みんなの一覧 */
export function HomePage({ posted, onCompose, onExpired, onLoggedOut }: Props) {
  const [tab, setTab] = useState<'all' | 'notice'>('all')
  const [posts, setPosts] = useState<Post[]>([])
  const [hasMore, setHasMore] = useState(false)
  const [state, setState] = useState<'loading' | 'ready' | 'failed'>('loading')
  const [name, setName] = useState('')
  const [iconPressed, setIconPressed] = useState(false)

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

  function load() {
    const before = posts.at(-1)?.id
    setState('loading')
    getPosts(before).then((result) => apply(result, before))
    if (name === '') {
      getMyName().then((found) => setName(found ?? ''))
    }
  }

  // 開いた時に 1 回だけ、一覧の始めと名前を読む
  useEffect(() => {
    getPosts().then((result) => {
      if (result.status === 'ok') {
        setPosts(result.posts)
        setHasMore(result.hasMore)
        setState('ready')
      } else {
        setState('failed')
        if (result.status === 'logged_out') onExpired()
      }
    })
    getMyName().then((found) => setName(found ?? ''))
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  return (
    <main className="home">
      <header className="home-bar">
        <div className="tabs">
          <button type="button" aria-pressed={tab === 'all'} onClick={() => setTab('all')}>
            みんな
          </button>
          <button type="button" aria-pressed={tab === 'notice'} onClick={() => setTab('notice')}>
            お知らせ
          </button>
        </div>
        <button type="button" className="me" onClick={() => setIconPressed(true)}>
          <span className="avatar" aria-hidden="true" />
          {[...name].slice(0, 3).join('')}
          {/* 見えている名前も読み上げに入れる（声で押す人が、見えている文字で呼べるように） */}
          <span className="visually-hidden">{name && '、'}自分のページ</span>
        </button>
      </header>
      <h1 className="visually-hidden">{tab === 'all' ? 'みんな' : 'お知らせ'}</h1>
      {iconPressed && (
        <p className="home-note" role="status">
          自分のページは開発中です
        </p>
      )}

      {tab === 'notice' ? (
        <>
          <p className="home-note">お知らせは開発中です</p>
          {sampleNotices.map((notice) => (
            <p className="card card-notice" key={notice}>
              {notice}
            </p>
          ))}
        </>
      ) : (
        <>
          {posted && (
            <p className="card card-posted" role="status">
              掲載しました
            </p>
          )}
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
      )}

      <LogoutButton onLoggedOut={onLoggedOut} />
      <div className="home-foot">
        <button type="button" className="compose-open" onClick={() => onCompose(posts[0]?.id ?? 0)}>
          写真を載せる
        </button>
      </div>
    </main>
  )
}
