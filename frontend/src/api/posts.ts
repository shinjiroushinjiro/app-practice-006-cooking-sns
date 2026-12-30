import { authFetch } from './session.ts'

export type Post = {
  id: number
  authorName: string
  dishName: string
  body: string
  createdAt: string
  mine: boolean
}

export type PostInput = {
  dishName: string
  body: string
}

export type PageResult =
  | { status: 'ok'; posts: Post[]; hasMore: boolean }
  | { status: 'logged_out' }
  | { status: 'failed' }

/** created は投稿できた。unknown は、載ったかどうかが分からない（通信が切れた、サーバーの失敗） */
export type CreateResult = 'created' | 'refused' | 'logged_out' | 'unknown'

/** 新しい順に 10 件。before を付けると、その番号より古い投稿 */
export async function getPosts(before?: number): Promise<PageResult> {
  try {
    const response = await authFetch(before === undefined ? '/api/posts' : `/api/posts?before=${before}`)
    if (response === 'logged_out') {
      return { status: 'logged_out' }
    }
    if (response.status !== 200) {
      return { status: 'failed' }
    }
    const { posts, hasMore } = await response.json()
    return { status: 'ok', posts, hasMore }
  } catch {
    return { status: 'failed' }
  }
}

export async function createPost(input: PostInput): Promise<CreateResult> {
  try {
    const response = await authFetch('/api/posts', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
    })
    if (response === 'logged_out') {
      return 'logged_out'
    }
    if (response.status === 201) {
      return 'created'
    }
    return response.status === 400 ? 'refused' : 'unknown'
  } catch {
    return 'unknown'
  }
}

/** 右上に出す自分の名前。読めない時は null */
export async function getMyName(): Promise<string | null> {
  try {
    const response = await authFetch('/api/me')
    if (response === 'logged_out' || response.status !== 200) {
      return null
    }
    const { name } = await response.json()
    return name
  } catch {
    return null
  }
}
