export type RegisterInput = {
  inviteCode: string
  name: string
  loginId: string
  password: string
}

export type RegisterResult =
  | { ok: true; accessToken: string }
  | { ok: false; reason: 'invite_code_unusable' | 'login_id_taken' | 'server_failed' | 'not_connected' }

export type LoginInput = {
  loginId: string
  password: string
}

export type LoginResult =
  | { ok: true; accessToken: string }
  | { ok: false; reason: 'login_failed' | 'account_suspended' | 'account_locked' | 'server_failed' | 'not_connected' }

export type RefreshResult =
  | { status: 'logged_in'; accessToken: string }
  | { status: 'logged_out' }
  | { status: 'unreachable' }

/** 返事を待つ時間の上限。サーバーは、DB につながらない時に 5 秒で失敗を返すので、それより長くする */
const TIMEOUT_MS = 15_000

/** ログインの API を呼ぶ。refresh token は、ブラウザーが HttpOnly Cookie として保存する（画面のコードは触れない）。 */
export async function login(input: LoginInput): Promise<LoginResult> {
  try {
    const response = await fetch('/api/auth/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
      signal: AbortSignal.timeout(TIMEOUT_MS),
    })
    if (response.status === 200) {
      const { accessToken } = await response.json()
      return { ok: true, accessToken }
    }
    // 入力の形が違う（400）は、ID かパスワードの打ち間違い
    if (response.status === 400) {
      return { ok: false, reason: 'login_failed' }
    }
    const body = await response.json().catch(() => null)
    const reason = body?.reason
    if (reason === 'login_failed' || reason === 'account_suspended' || reason === 'account_locked') {
      return { ok: false, reason }
    }
    return { ok: false, reason: 'server_failed' }
  } catch {
    return { ok: false, reason: 'not_connected' }
  }
}

/** Cookie の refresh token で、access token を出し直す。開いた時に、ログインしたままかを調べる。 */
export async function refresh(): Promise<RefreshResult> {
  try {
    const response = await fetch('/api/auth/refresh', { method: 'POST', signal: AbortSignal.timeout(TIMEOUT_MS) })
    if (response.status === 200) {
      const { accessToken } = await response.json()
      return { status: 'logged_in', accessToken }
    }
    // 401 の時だけ「ログインしていない」。サーバーの失敗で、ログインの画面に戻さない
    return { status: response.status === 401 ? 'logged_out' : 'unreachable' }
  } catch {
    return { status: 'unreachable' }
  }
}

/** ログアウトの API を呼ぶ。できなかった時は false（Cookie が残るので、ログインしたまま）。 */
export async function logout(): Promise<boolean> {
  try {
    const response = await fetch('/api/auth/logout', { method: 'POST', signal: AbortSignal.timeout(TIMEOUT_MS) })
    return response.status === 204
  } catch {
    return false
  }
}

/** 登録の窓口を呼ぶ。失敗した時は、画面が文を選べるように、理由の名前だけを返す。 */
export async function register(input: RegisterInput): Promise<RegisterResult> {
  try {
    const response = await fetch('/api/auth/register', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
      signal: AbortSignal.timeout(TIMEOUT_MS),
    })
    if (response.status === 201) {
      const { accessToken } = await response.json()
      return { ok: true, accessToken }
    }
    // 失敗の返事は、中身が空のこともある
    const body = await response.json().catch(() => null)
    if (body?.reason === 'invite_code_unusable' || body?.reason === 'login_id_taken') {
      return { ok: false, reason: body.reason }
    }
    return { ok: false, reason: 'server_failed' }
  } catch {
    // 返事が届かなかった時（待つ時間の上限を過ぎた時も）だけ、ここに来る
    return { ok: false, reason: 'not_connected' }
  }
}
