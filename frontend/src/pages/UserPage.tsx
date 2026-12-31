import { useEffect, useState } from 'react'
import { getPosts, type PageResult } from '../api/posts.ts'
import { getProfile, type Profile, type ProfileResult } from '../api/users.ts'
import { Avatar, IconDialog } from '../components/Avatar.tsx'
import { PostList } from '../components/PostList.tsx'
import { usePostList } from '../components/usePostList.ts'

type Props = {
  userId: number
  backLabel: string
  /** 投稿の詳細を開く時 */
  onOpen: (id: number) => void
  onBack: () => void
  /** ログインが切れた時 */
  onExpired: () => void
}

/** ほかの人のページ。名前と一言と、その人の投稿 */
export function UserPage({ userId, backLabel, onOpen, onBack, onExpired }: Props) {
  const [profile, setProfile] = useState<Profile | null>(null)
  const [missing, setMissing] = useState(false)
  const [iconOpen, setIconOpen] = useState(false)
  const list = usePostList(readPage, () => {
    // 窓を開いたまま画面が隠れると、見えないまま、ログインの欄を押せなくなる
    setIconOpen(false)
    onExpired()
  })

  // 詳細から戻った時は、投稿を読み直さないので、名前と一言だけを読む
  useEffect(() => {
    if (list.state === 'ready') {
      readProfile()
    }
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  async function readProfile(): Promise<ProfileResult> {
    const result = await getProfile(userId)
    if (result.status === 'ok') {
      setProfile(result.profile)
    }
    setMissing(result.status === 'not_found')
    return result
  }

  /** いない人と、投稿が 0 件の人を見分けるため、先に名前と一言を読む */
  async function readPage(before?: number): Promise<PageResult> {
    if (profile === null) {
      const result = await readProfile()
      if (result.status !== 'ok') {
        return result.status === 'not_found' ? { status: 'failed' } : result
      }
    }
    return getPosts(before, userId)
  }

  // 詳細から戻った時に名前を読めなくても、投稿に付いている名前を出す
  const name = profile?.name ?? list.posts[0]?.authorName ?? ''

  return (
    <main className="home">
      <h1 className="visually-hidden">{name ? `${name}のページ` : 'ほかの人のページ'}</h1>
      <div className="my-head">
        <button type="button" className="my-back" onClick={onBack}>
          <span aria-hidden="true">‹ </span>
          {backLabel}
        </button>
        {!missing && (
          <div className="my-who">
            <button type="button" className="icon-open" onClick={() => setIconOpen(true)}>
              <Avatar userId={userId} />
              <span className="visually-hidden">アイコンを大きく見る</span>
            </button>
            <div className="my-text">
              <p className="my-name">{name}</p>
              {profile?.bio && <p className="my-bio">{profile.bio}</p>}
            </div>
          </div>
        )}
      </div>
      {iconOpen && <IconDialog userId={userId} name={name} onClose={() => setIconOpen(false)} />}
      {missing ? (
        <p className="error home-note" role="alert">
          この人は見つかりませんでした
        </p>
      ) : (
        <PostList
          {...list}
          onExpired={onExpired}
          onOpen={(post) => {
            list.keep(post.id)
            onOpen(post.id)
          }}
        />
      )}
    </main>
  )
}
