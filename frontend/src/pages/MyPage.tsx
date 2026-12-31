import { useEffect, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import { getPosts, type PageResult } from '../api/posts.ts'
import { getMe, type MeResult, type Profile } from '../api/users.ts'
import type { Author } from '../components/AuthorName.tsx'
import { Avatar } from '../components/Avatar.tsx'
import { Button } from '../components/Button.tsx'
import { keptList } from '../components/keptLists.ts'
import { LogoutButton } from '../components/LogoutButton.tsx'
import { PostActions } from '../components/PostActions.tsx'
import { PostList } from '../components/PostList.tsx'
import { SavedPosts } from '../components/SavedPosts.tsx'
import { useListKey, usePostList } from '../components/usePostList.ts'

type Props = {
  /** 掲載や保存をして戻ってきた時の知らせ。無い時は null */
  notice: string | null
  backLabel: string
  /** プロフィールの「直す」を押した時 */
  onEditProfile: () => void
  /** 投稿の「直す」を押した時 */
  onEdit: (id: number) => void
  /** 投稿の詳細を開く時 */
  onOpen: (id: number) => void
  /** 「保存した料理」で、ほかの人の名前を押した時 */
  onAuthor: (author: Author) => void
  /** 投稿が 0 件の時の「写真を載せる」を押した時 */
  onCompose: () => void
  onBack: () => void
  /** ログインが切れた時 */
  onExpired: () => void
  onLoggedOut: () => void
}

/** 自分のページ。自分の投稿と、ログアウト */
export function MyPage(props: Props) {
  const { notice, backLabel, onEditProfile, onEdit, onOpen, onAuthor, onCompose, onBack } = props
  const { onExpired, onLoggedOut } = props
  const savedKey = useListKey('saved')
  // 「保存した料理」から開いた画面から戻った時は、同じ方を見せる
  const [tab, setTab] = useState<'mine' | 'saved'>(() => (keptList(savedKey) ? 'saved' : 'mine'))
  const [profile, setProfile] = useState<Profile | null>(null)
  const [deletedIds, setDeletedIds] = useState<number[]>([])
  const myId = useRef<number | null>(null)
  const list = usePostList(readPage, onExpired)

  // 詳細から戻った時は、投稿を読み直さないので、名前と一言だけを読む
  useEffect(() => {
    if (list.state === 'ready') {
      readMe()
    }
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  async function readMe(): Promise<MeResult> {
    const result = await getMe()
    if (result.status === 'ok') {
      myId.current = result.profile.id
      setProfile(result.profile)
    }
    return result
  }

  /** 自分の番号が分かってから、その番号の人の投稿を読む */
  async function readPage(before?: number): Promise<PageResult> {
    if (myId.current === null) {
      const result = await readMe()
      if (result.status !== 'ok') {
        return result
      }
      return getPosts(before, result.profile.id)
    }
    return getPosts(before, myId.current)
  }

  /** 押したボタンが無くなるので、キーボードと読み上げの位置を「消しました」に移す */
  function showDeleted(id: number) {
    // 知らせが画面に出てから移すため、すぐに描く
    flushSync(() => setDeletedIds((before) => [...before, id]))
    document.getElementById(`deleted-${id}`)?.focus()
  }

  return (
    <main className="home">
      <h1 className="visually-hidden">自分のページ</h1>
      <div className="my-head">
        <button type="button" className="my-back" onClick={onBack}>
          <span aria-hidden="true">‹ </span>
          {backLabel}
        </button>
        <div className="my-who">
          {/* アイコンや名前を押しても開く。読み上げとキーボードには、右の「直す」だけを案内する */}
          <div className="my-touch" onClick={onEditProfile}>
            <Avatar userId={profile?.id} />
            <div className="my-text">
              <p className="my-name">{profile?.name}</p>
              {profile && <p className="my-bio">{profile.bio || '一言はまだありません'}</p>}
            </div>
          </div>
          <Button aria-label="プロフィールを直す" onClick={onEditProfile}>
            直す
          </Button>
        </div>
        <div className="my-tabs">
          <div className="tabs">
            <button type="button" aria-pressed={tab === 'mine'} onClick={() => setTab('mine')}>
              自分の投稿
            </button>
            <button type="button" aria-pressed={tab === 'saved'} onClick={() => setTab('saved')}>
              保存した料理
            </button>
          </div>
        </div>
      </div>

      {tab === 'saved' ? (
        <SavedPosts
          onOpen={onOpen}
          onAuthor={onAuthor}
          onMine={() => {
            setTab('mine')
            window.scrollTo(0, 0)
          }}
          onExpired={onExpired}
        />
      ) : (
        <>
          {notice && (
            <p className="card card-posted" role="status">
              {notice}
            </p>
          )}
          <PostList
            {...list}
            deletedIds={deletedIds}
            onExpired={onExpired}
            onOpen={(post) => {
              // 「消しました」の知らせは、戻った時には出さない
              list.keep(post.id, deletedIds)
              onOpen(post.id)
            }}
            foot={(post) => (
              <PostActions
                post={post}
                onEdit={() => onEdit(post.id)}
                onDeleted={() => showDeleted(post.id)}
                onExpired={onExpired}
              />
            )}
          />
          {list.state === 'ready' && list.posts.length === 0 && (
            <div className="my-compose">
              <button type="button" className="compose-open" onClick={onCompose}>
                写真を載せる
              </button>
            </div>
          )}
        </>
      )}

      <LogoutButton onLoggedOut={onLoggedOut} />
    </main>
  )
}
