import { useState } from 'react'
import { logout } from '../api/auth.ts'
import { Button } from '../components/Button.tsx'
import { ConfirmDialog } from '../components/ConfirmDialog.tsx'

type Props = {
  onLoggedOut: () => void
}

/** 仮の一覧。投稿の機能を作る時に、中身を作る。ログアウトのボタンは、自分のページを作る時に移す。 */
export function HomePage({ onLoggedOut }: Props) {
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
    <main>
      <h1>みんな</h1>
      <p>まだ投稿はありません</p>
      <div className="home-logout">
        <Button onClick={open}>ログアウト</Button>
      </div>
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
    </main>
  )
}
