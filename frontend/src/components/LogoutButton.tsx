import { useState } from 'react'
import { logout } from '../api/auth.ts'
import { Button } from './Button.tsx'
import { ConfirmDialog } from './ConfirmDialog.tsx'

/** 確認付きのログアウト。自分のページを作る時に、そこへ移す。 */
export function LogoutButton({ onLoggedOut }: { onLoggedOut: () => void }) {
  const [confirming, setConfirming] = useState(false)
  const [sending, setSending] = useState(false)
  const [failure, setFailure] = useState<string | null>(null)

  function open() {
    setFailure(null)
    setConfirming(true)
  }

  async function confirm() {
    setFailure(null)
    setSending(true)
    const done = await logout()
    setSending(false)
    // できていないのにログインの画面に戻すと、開き直した時にログインしたままになる
    if (done) {
      onLoggedOut()
    } else {
      setFailure('ログアウトできませんでした。\nもう一度お試しください')
    }
  }

  return (
    <div className="home-logout">
      <Button onClick={open}>ログアウト</Button>
      {confirming && (
        <ConfirmDialog
          title="ログアウトしますか？"
          message="もう一度使う時は、ID とパスワードを入力します"
          confirmLabel="ログアウトする"
          busy={sending}
          failure={failure}
          onConfirm={confirm}
          onCancel={() => setConfirming(false)}
        />
      )}
    </div>
  )
}
