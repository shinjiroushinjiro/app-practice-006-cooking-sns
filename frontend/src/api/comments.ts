import type { Post } from './posts.ts'
import { authFetch } from './session.ts'

export type Comment = {
  id: number
  authorId: number
  authorName: string
  body: string
  createdAt: string
  mine: boolean
}

export type DetailResult =
  /** comments は古い順に全部 */
  | { status: 'ok'; post: Post; comments: Comment[] }
  | { status: 'not_found' }
  | { status: 'logged_out' }
  | { status: 'failed' }

/** unknown は、届いたかどうかが分からない（通信が切れた、サーバーの失敗） */
export type SendResult =
  | { status: 'created'; comment: Comment }
  | { status: 'refused' }
  | { status: 'not_found' }
  | { status: 'logged_out' }
  | { status: 'unknown' }

/** 投稿 1 件と、そのコメント */
export async function getDetail(postId: number): Promise<DetailResult> {
  // URL に数字でない物を入れた時
  if (!Number.isSafeInteger(postId)) {
    return { status: 'not_found' }
  }
  try {
    const response = await authFetch(`/api/posts/${postId}`)
    if (response === 'logged_out') {
      return { status: 'logged_out' }
    }
    if (response.status === 404) {
      return { status: 'not_found' }
    }
    if (response.status !== 200) {
      return { status: 'failed' }
    }
    const { post, comments } = await response.json()
    return { status: 'ok', post, comments }
  } catch {
    return { status: 'failed' }
  }
}

export async function sendComment(postId: number, body: string): Promise<SendResult> {
  try {
    const response = await authFetch(`/api/posts/${postId}/comments`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ body }),
    })
    if (response === 'logged_out') {
      return { status: 'logged_out' }
    }
    switch (response.status) {
      case 201:
        return { status: 'created', comment: await response.json() }
      case 400:
        return { status: 'refused' }
      case 404:
        return { status: 'not_found' }
      default:
        return { status: 'unknown' }
    }
  } catch {
    return { status: 'unknown' }
  }
}

/** もう無い時（404）も、消えているので deleted */
export async function deleteComment(id: number): Promise<'deleted' | 'logged_out' | 'failed'> {
  try {
    const response = await authFetch(`/api/comments/${id}`, { method: 'DELETE' })
    if (response === 'logged_out') {
      return 'logged_out'
    }
    return response.status === 204 || response.status === 404 ? 'deleted' : 'failed'
  } catch {
    return 'failed'
  }
}
