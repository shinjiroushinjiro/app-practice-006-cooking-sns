import { useEffect, useState } from 'react'
import { getAnnouncements, type Announcement, type AnnouncementsResult } from '../api/announcements.ts'
import type { Me } from '../api/users.ts'
import { Button } from '../components/Button.tsx'
import { HomeBar } from '../components/HomeBar.tsx'
import { useReadMe } from '../components/useReadMe.ts'
import { dateText } from '../dateText.ts'

type Props = {
  /** 掲載して戻ってきた時は true。「掲載しました」を出す */
  posted: boolean
  me: Me | null
  onMe: (me: Me) => void
  /** 「みんな」を押した時 */
  onTab: () => void
  onMyPage: () => void
  /** 「お知らせを書く」を押した時。今の一番新しい番号を渡す。まだ読めていない時は undefined */
  onCompose: (newestId?: number) => void
  /** ログインが切れた時 */
  onExpired: () => void
}

/** お知らせの一覧 */
export function AnnouncementsPage({ posted, me, onMe, onTab, onMyPage, onCompose, onExpired }: Props) {
  const [pinned, setPinned] = useState<Announcement[]>([])
  const [others, setOthers] = useState<Announcement[]>([])
  const [hasMore, setHasMore] = useState(false)
  const [state, setState] = useState<'loading' | 'ready' | 'failed'>('loading')
  // 開いた時に読めた、一番新しい番号
  const [newestId, setNewestId] = useState<number>()
  const readMeAgain = useReadMe(me, onMe)

  function apply(result: AnnouncementsResult, before?: number) {
    if (result.status !== 'ok') {
      // 見えている物は残す
      setState('failed')
      if (result.status === 'logged_out') onExpired()
      return
    }
    setPinned(result.pinned)
    setOthers((shown) => (before === undefined ? result.announcements : [...shown, ...result.announcements]))
    setHasMore(result.hasMore)
    if (before === undefined) {
      setNewestId(Math.max(0, result.pinned[0]?.id ?? 0, result.announcements[0]?.id ?? 0))
    }
    setState('ready')
  }

  // 開いた時に 1 回だけ読む
  useEffect(() => {
    getAnnouncements().then((result) => apply(result))
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  function load() {
    const before = others.at(-1)?.id
    setState('loading')
    getAnnouncements(before).then((result) => apply(result, before))
    readMeAgain()
  }

  const empty = pinned.length === 0 && others.length === 0
  return (
    <main className="home">
      <HomeBar tab="news" me={me} onTab={onTab} onMyPage={onMyPage} />
      <h1 className="visually-hidden">お知らせ</h1>
      {posted && (
        <p className="card card-posted" role="status">
          掲載しました
        </p>
      )}
      {pinned.map((each) => (
        <article className="card" key={each.id}>
          <p className="news-mark">大事なお知らせ</p>
          <NewsText news={each} />
        </article>
      ))}
      {others.map((each) => (
        <article className="card" key={each.id}>
          <NewsText news={each} />
        </article>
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
        {state === 'ready' && empty && <p role="status">まだお知らせはありません</p>}
        {state === 'ready' && hasMore && <Button onClick={load}>前のお知らせをもっと見る</Button>}
        {state === 'ready' && !hasMore && !empty && <p>ここまでです</p>}
      </div>
      {me?.isTeacher && (
        <div className="home-foot">
          <button type="button" className="compose-open" onClick={() => onCompose(newestId)}>
            お知らせを書く
          </button>
        </div>
      )}
    </main>
  )
}

function NewsText({ news }: { news: Announcement }) {
  return (
    <>
      <p>
        <time dateTime={news.createdAt}>{dateText(news.createdAt)}</time>
      </p>
      <p className="card-body news-body">{news.body}</p>
    </>
  )
}
