import { getDetail } from './comments.ts'
import { authFetch, renewAccessToken } from './session.ts'
import type { Stamp } from './stamps.ts'

export type Post = {
  id: number
  authorId: number
  authorName: string
  dishName: string
  body: string
  createdAt: string
  mine: boolean
  /** 写真の番号。並ぶ順 */
  imageIds: number[]
  /** いつも 3 種類。並ぶ順 */
  stamps: Stamp[]
  commentCount: number
  /** 自分が保存しているか */
  pinned: boolean
  /** 見た人数。自分の投稿の時だけ。ほかの人の投稿では null */
  viewCount: number | null
}

/** 投稿の一部を差し替える関数。スタンプと保存を同時に送っていても、ほかの所を古い内容で上書きしないため */
export type PostChange = (post: Post) => Post

/** 1 種類のスタンプを差し替えた投稿 */
export function withStamp(post: Post, stamp: Stamp): Post {
  return { ...post, stamps: post.stamps.map((each) => (each.kind === stamp.kind ? stamp : each)) }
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

export type OwnPostResult =
  | { status: 'ok'; post: Post }
  | { status: 'not_found' }
  | { status: 'logged_out' }
  | { status: 'failed' }

/** failed は、保存できたかどうかが分からない（通信が切れた、サーバーの失敗） */
export type UpdateResult = 'saved' | 'refused' | 'forbidden' | 'not_found' | 'logged_out' | 'failed'

/** 新しい順に 10 件。before を付けるとその番号より古い投稿、authorId を付けるとその人の投稿だけ */
export async function getPosts(before?: number, authorId?: number): Promise<PageResult> {
  return readPage(authorId === undefined ? '/api/posts' : `/api/users/${authorId}/posts`, before)
}

/** 料理名か感想に word が入っている投稿だけ。word が空なら全部 */
export async function searchPosts(word: string, before?: number): Promise<PageResult> {
  return readPage('/api/posts', before, word)
}

/** 自分が保存した投稿だけ */
export async function getPinnedPosts(before?: number): Promise<PageResult> {
  return readPage('/api/me/pins', before)
}

async function readPage(path: string, before?: number, word = ''): Promise<PageResult> {
  try {
    const params = new URLSearchParams()
    if (word) params.set('q', word)
    if (before !== undefined) params.set('before', String(before))
    const response = await authFetch(params.size > 0 ? `${path}?${params}` : path)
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

/** 直すために、自分の投稿を 1 件読む。他人の投稿は、見つからない時と同じにする */
export async function getOwnPost(id: number): Promise<OwnPostResult> {
  const detail = await getDetail(id)
  if (detail.status !== 'ok') {
    return detail
  }
  return detail.post.mine ? { status: 'ok', post: detail.post } : { status: 'not_found' }
}

/** 料理名と感想を直す */
export async function updatePost(id: number, input: PostInput): Promise<UpdateResult> {
  try {
    const response = await authFetch(`/api/posts/${id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
    })
    if (response === 'logged_out') {
      return 'logged_out'
    }
    switch (response.status) {
      case 200:
        return 'saved'
      case 400:
        return 'refused'
      case 403:
        return 'forbidden'
      case 404:
        return 'not_found'
      default:
        return 'failed'
    }
  } catch {
    return 'failed'
  }
}

/** 投稿を写真ごと消す。もう無い時（404）も、消えているので deleted */
export async function deletePost(id: number): Promise<'deleted' | 'logged_out' | 'failed'> {
  try {
    const response = await authFetch(`/api/posts/${id}`, { method: 'DELETE' })
    if (response === 'logged_out') {
      return 'logged_out'
    }
    return response.status === 204 || response.status === 404 ? 'deleted' : 'failed'
  } catch {
    return 'failed'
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
