import { useEffect, useId, useRef, useState, type SubmitEvent } from 'react'
import { flushSync } from 'react-dom'
import { getDetail, sendComment, type Comment, type DetailResult } from '../api/comments.ts'
import { withStamp, type Post } from '../api/posts.ts'
import { Button } from '../components/Button.tsx'
import { CommentItem } from '../components/CommentItem.tsx'
import { LeaveConfirm } from '../components/LeaveConfirm.tsx'
import { PostCard } from '../components/PostCard.tsx'
import { remaining } from './postRules.ts'

const COMMENT_MAX = 200

const GONE = 'この投稿は消されています'

type Props = {
  postId: number
  /** ログインした回数。入り直したら、書いた文は残して、投稿とコメントを読み直す */
  entered: number
  /** ログインが切れて、この画面を隠している */
  expired: boolean
  /** 投稿を読んだ時と、スタンプやコメントの件数が変わった時 */
  onChanged: (post: Post) => void
  /** 投稿が消されていた時 */
  onGone: () => void
  /** 前の画面へ戻る。書きかけがある時は、確認の窓で止まる */
  onClose: () => void
  onExpired: (doing: 'reading' | 'writing') => void
}

/** 投稿の詳細。コメントを読む・書く・消す */
export function DetailPage({ postId, entered, expired, onChanged, onGone, onClose, onExpired }: Props) {
  const [post, setPost] = useState<Post | null>(null)
  const [comments, setComments] = useState<Comment[]>([])
  const [state, setState] = useState<'loading' | 'ready' | 'failed' | 'gone'>('loading')
  const [reading, setReading] = useState(0)
  const [body, setBody] = useState('')
  const [error, setError] = useState('')
  const [failure, setFailure] = useState('')
  const [sending, setSending] = useState(false)
  // 前の送信が、届いたかどうか分からないまま終わった。その時までにあった、一番新しいコメントの番号
  const [unsureAfter, setUnsureAfter] = useState<number | null>(null)
  const [deleted, setDeleted] = useState(false)
  const bodyRef = useRef<HTMLTextAreaElement>(null)
  const headingRef = useRef<HTMLHeadingElement>(null)
  const never = useRef(false)
  const bodyId = useId()

  const written = body.trim() !== ''
  const left = remaining(body, COMMENT_MAX)

  function expire() {
    onExpired(written ? 'writing' : 'reading')
  }

  function apply(result: DetailResult) {
    if (result.status === 'ok') {
      setPost(result.post)
      setComments(result.comments)
      setState('ready')
    } else if (result.status === 'not_found') {
      setState('gone')
      onGone()
    } else {
      // 見えている物は残す
      setState('failed')
      if (result.status === 'logged_out') {
        expire()
      }
    }
  }

  // 開いた時と、ログインし直した時と、「もう一度」を押した時に読む
  useEffect(() => {
    let old = false
    getDetail(postId).then((result) => {
      if (!old) {
        apply(result)
      }
    })
    return () => {
      old = true
    }
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [entered, reading])

  // 戻った時の一覧と、数を合わせる
  useEffect(() => {
    if (post) {
      onChanged({ ...post, commentCount: comments.length })
    }
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [post, comments])

  /** 前の送信で届いていたか。読み直して、同じ文の自分のコメントが増えていれば届いている */
  async function alreadySent(sent: string, after: number): Promise<'yes' | 'no' | 'unknown' | 'logged_out'> {
    const result = await getDetail(postId)
    if (result.status !== 'ok') {
      return result.status === 'logged_out' ? 'logged_out' : 'unknown'
    }
    setPost(result.post)
    setComments(result.comments)
    return result.comments.some((each) => each.mine && each.id > after && each.body === sent) ? 'yes' : 'no'
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending) {
      return
    }
    const sent = body.trim()
    setFailure('')
    setDeleted(false)
    if (sent === '' || left.over) {
      setError(sent === '' ? 'コメントを入れてください' : `コメントは ${COMMENT_MAX} 文字までです`)
      bodyRef.current?.focus()
      return
    }

    setSending(true)
    const after = unsureAfter ?? comments.at(-1)?.id ?? 0
    // 二重に載らないように、送り直す前に確かめる。確かめられない時は、送らない
    let outcome = unsureAfter === null ? 'no' : await alreadySent(sent, after)
    if (outcome === 'no') {
      const result = await sendComment(postId, sent)
      if (result.status === 'created') {
        setComments((shown) => [...shown, result.comment])
        outcome = 'yes'
      } else if (result.status === 'unknown') {
        outcome = await alreadySent(sent, after)
        // 送った後に確かめて無かった時も、遅れて届くことがあるので、送り直す前にもう一度確かめる
        setUnsureAfter(after)
      } else if (result.status === 'logged_out') {
        outcome = 'logged_out'
      } else {
        setSending(false)
        if (result.status === 'not_found') {
          onGone()
        }
        setFailure(result.status === 'not_found' ? GONE : '送れませんでした。\nコメントを確かめてください')
        return
      }
    }
    setSending(false)
    if (outcome === 'yes') {
      setBody('')
      setUnsureAfter(null)
    } else if (outcome === 'logged_out') {
      expire()
    } else {
      setFailure('送れませんでした')
    }
  }

  function removed(id: number) {
    // 確認の窓が閉じてから移すため、すぐに描く
    flushSync(() => {
      setComments((shown) => shown.filter((each) => each.id !== id))
      setDeleted(true)
    })
    // 押したボタンが無くなるので、キーボードと読み上げの位置を見出しに移す
    headingRef.current?.focus({ preventScroll: true })
  }

  return (
    <main className="home">
      <h1 className="visually-hidden">投稿の詳細</h1>
      <div className="detail-head">
        <button type="button" className="my-back" onClick={onClose}>
          <span aria-hidden="true">‹ </span>一覧に戻る
        </button>
      </div>

      {post && state !== 'gone' && (
        <>
          <PostCard
            post={post}
            onStamped={(_, stamp) => setPost((shown) => shown && withStamp(shown, stamp))}
            onExpired={expire}
          />
          <section className="card comments">
            <h2 ref={headingRef} tabIndex={-1}>
              コメント {comments.length}件
            </h2>
            {deleted && <p role="status">コメントを消しました</p>}
            <ul>
              {comments.map((comment) => (
                <CommentItem
                  comment={comment}
                  onDeleted={() => removed(comment.id)}
                  onExpired={expire}
                  key={comment.id}
                />
              ))}
            </ul>
          </section>
          <form className="comment-form" onSubmit={submit} noValidate>
            <div className="field">
              <label htmlFor={bodyId}>コメントを書く</label>
              <p id={`${bodyId}-hint`} className={left.over ? 'field-hint over' : 'field-hint'}>
                {left.hint}
              </p>
              <textarea
                ref={bodyRef}
                id={bodyId}
                rows={3}
                aria-describedby={error ? `${bodyId}-hint ${bodyId}-error` : `${bodyId}-hint`}
                aria-invalid={left.over || error !== ''}
                value={body}
                readOnly={sending}
                onChange={(event) => {
                  setBody(event.target.value)
                  setError('')
                  setFailure('')
                }}
              />
              {error && (
                <p id={`${bodyId}-error`} className="error" role="alert">
                  {error}
                </p>
              )}
            </div>
            {failure && (
              <p className="error entry-failure" role="alert">
                {failure}
              </p>
            )}
            <Button type="submit" look="primary" disabled={sending}>
              {sending ? '送っています…' : failure === '送れませんでした' ? 'もう一度' : 'コメントを送る'}
            </Button>
          </form>
        </>
      )}

      <div className="home-end">
        {state === 'loading' && !post && <p role="status">読み込んでいます…</p>}
        {state === 'failed' && (
          <>
            <p className="error" role="alert">
              読み込めませんでした
            </p>
            <Button
              onClick={() => {
                setState('loading')
                setReading((count) => count + 1)
              }}
            >
              もう一度
            </Button>
          </>
        )}
        {(state === 'gone' || failure === GONE) && (
          <>
            {state === 'gone' && (
              <p className="error" role="alert">
                {GONE}
              </p>
            )}
            <Button onClick={onClose}>一覧に戻る</Button>
          </>
        )}
      </div>
      <LeaveConfirm dirty={written || sending} done={never} holding={sending || expired} />
    </main>
  )
}
