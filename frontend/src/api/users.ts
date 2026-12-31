import { authFetch } from './session.ts'

/** 会員のだれにでも見せる分 */
export type Profile = {
  id: number
  name: string
  /** 一言。書いていない人は空 */
  bio: string
}

export type ProfileInput = {
  name: string
  bio: string
}

export type MeResult = { status: 'ok'; profile: Profile } | { status: 'logged_out' } | { status: 'failed' }

export type ProfileResult = MeResult | { status: 'not_found' }

/** failed は、保存できたかどうかが分からない（通信が切れた、サーバーの失敗） */
export type SaveProfileResult = 'saved' | 'refused' | 'logged_out' | 'failed'

/** 自分の番号・名前・一言 */
export async function getMe(): Promise<MeResult> {
  const result = await readProfile('/api/me')
  return result.status === 'not_found' ? { status: 'failed' } : result
}

export async function getProfile(id: number): Promise<ProfileResult> {
  // URL に数字でない物を入れた時
  return Number.isSafeInteger(id) ? readProfile(`/api/users/${id}`) : { status: 'not_found' }
}

async function readProfile(path: string): Promise<ProfileResult> {
  try {
    const response = await authFetch(path)
    if (response === 'logged_out') {
      return { status: 'logged_out' }
    }
    if (response.status === 404) {
      return { status: 'not_found' }
    }
    if (response.status !== 200) {
      return { status: 'failed' }
    }
    const { id, name, bio } = await response.json()
    return { status: 'ok', profile: { id, name, bio } }
  } catch {
    return { status: 'failed' }
  }
}

/** 自分の名前と一言を直す */
export async function updateMe(input: ProfileInput): Promise<SaveProfileResult> {
  try {
    const response = await authFetch('/api/me', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
    })
    if (response === 'logged_out') {
      return 'logged_out'
    }
    if (response.status === 200) {
      return 'saved'
    }
    return response.status === 400 ? 'refused' : 'failed'
  } catch {
    return 'failed'
  }
}
