import { authFetch } from './session.ts'

export type StampKind = 'cheer' | 'like' | 'yummy'

export type Stamp = {
  kind: StampKind
  count: number
  /** 自分が押しているか */
  pressed: boolean
}

export type StampResult =
  | { status: 'ok'; stamps: Stamp[] }
  | { status: 'not_found' }
  | { status: 'logged_out' }
  | { status: 'failed' }

/** 押した状態（pressed が true）か、押していない状態にする。返事は、その投稿の今のスタンプ */
export async function setStamp(postId: number, kind: StampKind, pressed: boolean): Promise<StampResult> {
  try {
    const response = await authFetch(`/api/posts/${postId}/stamps/${kind}`, { method: pressed ? 'PUT' : 'DELETE' })
    if (response === 'logged_out') {
      return { status: 'logged_out' }
    }
    if (response.status === 404) {
      return { status: 'not_found' }
    }
    if (response.status !== 200) {
      return { status: 'failed' }
    }
    const { stamps } = await response.json()
    return { status: 'ok', stamps }
  } catch {
    return { status: 'failed' }
  }
}
