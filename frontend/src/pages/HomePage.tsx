import { useEffect, useState } from 'react'
import { getPosts } from '../api/posts.ts'
import { getMe, type MeResult, type Profile } from '../api/users.ts'
import type { Author } from '../components/AuthorName.tsx'
import { Avatar } from '../components/Avatar.tsx'
import { PostList } from '../components/PostList.tsx'
import { usePostList } from '../components/usePostList.ts'

type Props = {
  /** 掲載して戻ってきた時は true。「掲載しました」を出す */
  posted: boolean
  /** 「写真を載せる」を押した時。今の一番新しい投稿の番号を渡す（投稿できたかを確かめるため） */
  onCompose: (newestId: number) => void
  /** 右上のアイコンか、自分の投稿の「直す・消すは自分のページで」を押した時 */
  onMyPage: () => void
  /** 投稿の詳細を開く時 */
  onOpen: (id: number) => void
  /** 書いた人のページを開く時 */
  onAuthor: (author: Author) => void
  /** ログインが切れた時 */
  onExpired: () => void
}

/** 中身ができるまでの、お知らせの見本 */
const sampleNotices = [
  '（見本）1 月の料理教室は、第 2 土曜日です',
  '（見本）エプロンと手ふきを持ってきてください',
  '（見本）教室の写真を載せる時は、写る人に聞いてください',
]

/** みんなの一覧 */
export function HomePage({ posted, onCompose, onMyPage, onOpen, onAuthor, onExpired }: Props) {
  const [tab, setTab] = useState<'all' | 'notice'>('all')
  const [me, setMe] = useState<Profile | null>(null)
  const name = me?.name ?? ''
  const list = usePostList(getPosts, onExpired)

  function applyMe(result: MeResult) {
    if (result.status === 'ok') {
      setMe(result.profile)
    }
  }

  // 開いた時に 1 回だけ読む
  useEffect(() => {
    getMe().then(applyMe)
  }, [])

  function load() {
    list.load()
    if (me === null) {
      getMe().then(applyMe)
    }
  }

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
        <button type="button" className="me" onClick={onMyPage}>
          <Avatar userId={me?.id} />
          {[...name].slice(0, 3).join('')}
          {/* 見えている名前も読み上げに入れる（声で押す人が、見えている文字で呼べるように） */}
          <span className="visually-hidden">{name && '、'}自分のページ</span>
        </button>
      </header>
      <h1 className="visually-hidden">{tab === 'all' ? 'みんな' : 'お知らせ'}</h1>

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
          <PostList
            {...list}
            load={load}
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
        </>
      )}

      <div className="home-foot">
        <button type="button" className="compose-open" onClick={() => onCompose(list.posts[0]?.id ?? 0)}>
          写真を載せる
        </button>
      </div>
    </main>
  )
}
