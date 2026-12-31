import { authFetch } from './session.ts'

export type PinResult = 'ok' | 'not_found' | 'logged_out' | 'failed'

/** 投稿を、保存した状態（pinned が true）か、していない状態にする。変わるのは自分の分だけ */
export async function setPin(postId: number, pinned: boolean): Promise<PinResult> {
  try {
    const response = await authFetch(`/api/posts/${postId}/pin`, { method: pinned ? 'PUT' : 'DELETE' })
    if (response === 'logged_out') {
      return 'logged_out'
    }
    if (response.status === 404) {
      return 'not_found'
    }
    return response.status === 204 ? 'ok' : 'failed'
  } catch {
    return 'failed'
  }
}
