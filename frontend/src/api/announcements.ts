import { authFetch } from './session.ts'

export type Announcement = {
  id: number
  body: string
  createdAt: string
  /** 「2027-01-05」の形。この日の終わりまで上に固定する。固定しない時は null */
  pinnedUntil: string | null
}

export type AnnouncementInput = {
  body: string
  pinnedUntil: string | null
}

export type AnnouncementsResult =
  /** pinned は固定中の物の全部、announcements はほかの物を 10 件まで。どちらも新しい順 */
  | { status: 'ok'; pinned: Announcement[]; announcements: Announcement[]; hasMore: boolean }
  | { status: 'logged_out' }
  | { status: 'failed' }

/** not_teacher は先生ではない人。unknown は、届いたかどうかが分からない（通信が切れた、サーバーの失敗） */
export type AnnounceResult = 'created' | 'refused' | 'not_teacher' | 'logged_out' | 'unknown'

/** before より前の番号のお知らせ。渡さない時は、一番新しい所から */
export async function getAnnouncements(before?: number): Promise<AnnouncementsResult> {
  try {
    const response = await authFetch(`/api/announcements${before === undefined ? '' : `?before=${before}`}`)
    if (response === 'logged_out') {
      return { status: 'logged_out' }
    }
    if (response.status !== 200) {
      return { status: 'failed' }
    }
    const { pinned, announcements, hasMore } = await response.json()
    return { status: 'ok', pinned, announcements, hasMore }
  } catch {
    return { status: 'failed' }
  }
}

/** 書けるのは先生だけ */
export async function createAnnouncement(input: AnnouncementInput): Promise<AnnounceResult> {
  try {
    const response = await authFetch('/api/announcements', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
    })
    if (response === 'logged_out') {
      return 'logged_out'
    }
    switch (response.status) {
      case 201:
        return 'created'
      case 400:
        return 'refused'
      case 403:
        return 'not_teacher'
      default:
        return 'unknown'
    }
  } catch {
    return 'unknown'
  }
}
