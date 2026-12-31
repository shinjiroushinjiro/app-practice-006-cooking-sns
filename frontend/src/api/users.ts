import { authFetch, renewAccessToken } from './session.ts'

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

/** 自分のこと。isTeacher は「お知らせを書く」を出すかだけに使う（書けるかは API が確かめる） */
export type Me = Profile & { isTeacher: boolean }

type ReadResult<T> = { status: 'ok'; profile: T } | { status: 'logged_out' } | { status: 'failed' }

export type MeResult = ReadResult<Me>

export type ProfileResult = ReadResult<Profile> | { status: 'not_found' }

/** failed は、保存できたかどうかが分からない（通信が切れた、サーバーの失敗） */
export type SaveProfileResult = 'saved' | 'refused' | 'logged_out' | 'failed'

/** 自分の番号・名前・一言と、先生かどうか */
export async function getMe(): Promise<MeResult> {
  const result = await read<Me>('/api/me')
  return result.status === 'not_found' ? { status: 'failed' } : result
}

/**
 * access token を出し直してから、自分のことを読む。大きい写真を送る前に呼ぶ。
 * 出し直すと、別の画面で入り直した人に替わることがあるので、その後で読んで確かめる
 */
export async function getMeRenewed(): Promise<MeResult> {
  try {
    return (await renewAccessToken()) === 'logged_out' ? { status: 'logged_out' } : getMe()
  } catch {
    return { status: 'failed' }
  }
}

export async function getProfile(id: number): Promise<ProfileResult> {
  // URL に数字でない物を入れた時
  return Number.isSafeInteger(id) ? read<Profile>(`/api/users/${id}`) : { status: 'not_found' }
}

async function read<T>(path: string): Promise<ReadResult<T> | { status: 'not_found' }> {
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
    return { status: 'ok', profile: await response.json() }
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
