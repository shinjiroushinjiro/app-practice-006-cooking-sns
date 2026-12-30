import { Button } from '../components/Button.tsx'
import { EntryHeader } from '../components/EntryHeader.tsx'

/** 開いた時に、ログインしたままかを調べる間の画面。調べられなかった時は、もう一度押せる。 */
export function LoadingPage({ failed, onRetry }: { failed: boolean; onRetry: () => void }) {
  return (
    <main className="entry">
      <EntryHeader showManners />
      {failed ? (
        <>
          <p className="error entry-failure" role="alert">
            つながりませんでした。もう一度お試しください
          </p>
          <Button look="primary" onClick={onRetry}>
            もう一度
          </Button>
        </>
      ) : (
        <p role="status">読み込んでいます…</p>
      )}
    </main>
  )
}
