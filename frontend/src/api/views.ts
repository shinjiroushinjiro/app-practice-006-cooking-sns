import { authFetch } from './session.ts'

// 同じ投稿が何度映っても、送るのは 1 回だけにする（2 回届いても、API は 1 人と数える）
const sent = new Set<number>()

/** 投稿を見たことを送る。届かなくても、使っている人には知らせない。次に映った時に、もう一度送る */
export async function sendView(postId: number) {
  if (sent.has(postId)) {
    return
  }
  sent.add(postId)
  try {
    const response = await authFetch(`/api/posts/${postId}/view`, { method: 'PUT' })
    // 404 は、もう消された投稿
    if (response !== 'logged_out' && (response.status === 204 || response.status === 404)) {
      return
    }
  } catch {
    // 下で、送っていないことにする
  }
  sent.delete(postId)
}

/** 別の人が入り直した時に、その人の分も送れるようにする */
export function forgetViews() {
  sent.clear()
}
