import { authFetch } from './session.ts'

/** 写真を送る時は、遅い回線でも終わるように、長めに待つ */
const UPLOAD_TIMEOUT_MS = 60_000

/** failed は、保存できたかどうかが分からない（通信が切れた、サーバーの失敗） */
export type SaveIconResult = 'saved' | 'refused' | 'logged_out' | 'failed'

/** url は画面に出せる住所。選んでいない人は null。読んでいる間は undefined */
type Icon = { url?: string | null; reading: Promise<string | null> }

// 同じ人のアイコンが何度も並ぶので、1 人 1 回だけ読んで覚える
const icons = new Map<number, Icon>()

/** もう読んである時だけ返す */
export function loadedIcon(userId: number | undefined): string | null {
  return (userId !== undefined && icons.get(userId)?.url) || null
}

/** 読めない時は null（猫の絵を出す）。次に出す時に、もう一度読む */
export function readIcon(userId: number): Promise<string | null> {
  const known = icons.get(userId)
  if (known) {
    return known.reading
  }
  const icon: Icon = { reading: fetchIcon(userId) }
  icons.set(userId, icon)
  icon.reading = icon.reading.then(
    (url) => {
      icon.url = url
      return url
    },
    () => {
      if (icons.get(userId) === icon) {
        icons.delete(userId)
      }
      return null
    },
  )
  return icon.reading
}

/** <img> は access token を付けられないので、ここで取ってから表示する */
async function fetchIcon(userId: number): Promise<string | null> {
  const response = await authFetch(`/api/users/${userId}/icon`)
  if (response === 'logged_out' || (response.status !== 200 && response.status !== 204)) {
    throw new Error('icon')
  }
  return response.status === 204 ? null : URL.createObjectURL(await response.blob())
}

/** 覚えた物を捨てて、次に出す時に読み直させる。番号を渡さない時は全員分 */
export function forgetIcons(userId?: number) {
  for (const [id, icon] of icons) {
    if (userId === undefined || id === userId) {
      icons.delete(id)
      if (icon.url) {
        URL.revokeObjectURL(icon.url)
      }
    }
  }
}

/** 自分のアイコンを替える。前のアイコンは消える */
export async function updateIcon(userId: number, photo: Blob): Promise<SaveIconResult> {
  // 返事が届かなくても替わっていることがあるので、送る前に捨てる
  forgetIcons(userId)
  try {
    const form = new FormData()
    form.append('icon', photo, 'icon.jpg')
    const response = await authFetch('/api/me/icon', { method: 'PUT', body: form }, UPLOAD_TIMEOUT_MS)
    if (response === 'logged_out') {
      return 'logged_out'
    }
    if (response.status === 204) {
      return 'saved'
    }
    return response.status === 400 || response.status === 413 ? 'refused' : 'failed'
  } catch {
    return 'failed'
  }
}
