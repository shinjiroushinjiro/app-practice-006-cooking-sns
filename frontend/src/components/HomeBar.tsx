import type { Me } from '../api/users.ts'
import { Avatar } from './Avatar.tsx'

type Props = {
  /** 今開いている方 */
  tab: 'all' | 'news'
  /** 自分のこと。まだ読めていない時は null */
  me: Me | null
  /** もう一方を開く時 */
  onTab: () => void
  /** 右上のアイコンを押した時 */
  onMyPage: () => void
}

/** 「みんな／お知らせ」の切り替えと、自分のアイコン */
export function HomeBar({ tab, me, onTab, onMyPage }: Props) {
  const name = me?.name ?? ''
  // 「ゆい（」のように、かっこの途中で切れないようにする（かっこで始まる名前は、そのまま）
  const shortName = [...(name.split(/[（(]/)[0] || name)].slice(0, 3).join('')
  return (
    <header className="home-bar">
      <div className="tabs">
        <button type="button" aria-pressed={tab === 'all'} onClick={() => tab !== 'all' && onTab()}>
          みんな
        </button>
        <button type="button" aria-pressed={tab === 'news'} onClick={() => tab !== 'news' && onTab()}>
          お知らせ
        </button>
      </div>
      <button type="button" className="me" onClick={onMyPage}>
        <Avatar userId={me?.id} />
        {shortName}
        {/* 見えている名前も読み上げに入れる（声で押す人が、見えている文字で呼べるように） */}
        <span className="visually-hidden">{name && '、'}自分のページ</span>
      </button>
    </header>
  )
}
