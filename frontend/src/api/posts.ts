import { authFetch, renewAccessToken } from './session.ts'

export type Post = {
  id: number
  authorName: string
  dishName: string
  body: string
  createdAt: string
  mine: boolean
  /** 写真の番号。並ぶ順 */
  imageIds: number[]
}

/** 写真を送る時は、遅い回線でも終わるように、長めに待つ */
const UPLOAD_TIMEOUT_MS = 60_000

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

export async function createPost(input: PostInput, photos: Blob[]): Promise<CreateResult> {
  try {
    // 文字と写真を一度に送る。Content-Type は、ブラウザーが区切りと一緒に付ける
    const form = new FormData()
    form.append('dishName', input.dishName)
    form.append('body', input.body)
    photos.forEach((photo) => form.append('photos', photo, 'photo.jpg'))
    // 書いている間に access token が切れていても、写真を送る前に気づけるようにする
    if ((await renewAccessToken()) === 'logged_out') {
      return 'logged_out'
    }
    const response = await authFetch('/api/posts', { method: 'POST', body: form }, UPLOAD_TIMEOUT_MS)
    if (response === 'logged_out') {
      return 'logged_out'
    }
    if (response.status === 201) {
      return 'created'
    }
    return response.status === 400 || response.status === 413 ? 'refused' : 'unknown'
  } catch {
    return 'unknown'
  }
}

/** 写真を読む。<img> は access token を付けられないので、ここで取ってから表示する。読めない時は null */
export async function getImage(id: number): Promise<Blob | null> {
  try {
    const response = await authFetch(`/api/images/${id}`)
    if (response === 'logged_out' || response.status !== 200) {
      return null
    }
    return await response.blob()
  } catch {
    return null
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
