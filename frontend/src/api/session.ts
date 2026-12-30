import { refresh } from './auth.ts'

/** 返事を待つ時間の上限（auth.ts と同じ） */
const TIMEOUT_MS = 15_000

// ログインした人を見分ける access token。画面を開いている間だけ覚え、スマホの中には保存しない
let accessToken: string | null = null

export function setAccessToken(token: string | null) {
  accessToken = token
}

/**
 * access token を出し直す。refresh token が使えない時は 'logged_out'。つながらない時は例外になる。
 * 大きい本文を送る前にも呼ぶ。API は本文を読まずに 401 で断るので、返事が画面に届かず、通信の失敗になることがあるため。
 */
export async function renewAccessToken(): Promise<'renewed' | 'logged_out'> {
  const renewed = await refresh()
  if (renewed.status === 'logged_out') {
    return 'logged_out'
  }
  if (renewed.status === 'unreachable') {
    throw new Error('unreachable')
  }
  accessToken = renewed.accessToken
  return 'renewed'
}

/**
 * ログインした人の API を呼ぶ。access token は 15 分で切れるので、401 の時は 1 回だけ出し直して、もう一度呼ぶ。
 * refresh token も使えない時は 'logged_out'。つながらない時は例外になる。
 */
export async function authFetch(
  path: string,
  init: RequestInit = {},
  timeoutMs = TIMEOUT_MS,
): Promise<Response | 'logged_out'> {
  const send = () =>
    fetch(path, {
      ...init,
      headers: { ...init.headers, Authorization: `Bearer ${accessToken}` },
      signal: AbortSignal.timeout(timeoutMs),
    })
  const response = await send()
  if (response.status !== 401) {
    return response
  }
  return (await renewAccessToken()) === 'logged_out' ? 'logged_out' : send()
}
