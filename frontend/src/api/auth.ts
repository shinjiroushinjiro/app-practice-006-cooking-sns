export type RegisterInput = {
  inviteCode: string
  name: string
  loginId: string
  password: string
}

export type RegisterResult =
  | { ok: true; accessToken: string }
  | { ok: false; reason: 'invite_code_unusable' | 'login_id_taken' | 'server_failed' | 'not_connected' }

/** 登録の窓口を呼ぶ。失敗した時は、画面が文を選べるように、理由の名前だけを返す。 */
export async function register(input: RegisterInput): Promise<RegisterResult> {
  try {
    const response = await fetch('/api/auth/register', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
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
    // 返事が届かなかった時だけ、ここに来る
    return { ok: false, reason: 'not_connected' }
  }
}
