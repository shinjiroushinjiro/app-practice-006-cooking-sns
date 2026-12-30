import { useId, useRef, useState, type SubmitEvent } from 'react'
import { createPost, getPosts, type CreateResult, type PostInput } from '../api/posts.ts'
import { Button } from '../components/Button.tsx'
import { ConfirmDialog } from '../components/ConfirmDialog.tsx'
import { TextField } from '../components/TextField.tsx'

const DISH_MAX = 50
const BODY_MAX = 500

type Errors = Partial<Record<keyof PostInput, string>>

type Props = {
  /** この画面を開いた時の、一番新しい投稿の番号 */
  newestId: number
  onPosted: () => void
  onBack: () => void
  onExpired: () => void
}

/** 文字数は、API と同じく code point で数える（絵文字 1 つは 1 文字） */
function remaining(value: string, max: number) {
  const left = max - [...value.trim()].length
  return left >= 0 ? `あと ${left} 文字` : `${-left} 文字多いです`
}

function check(input: PostInput): Errors {
  const errors: Errors = {}
  if (input.dishName === '') errors.dishName = '料理名を入れてください'
  else if ([...input.dishName].length > DISH_MAX) errors.dishName = `料理名は ${DISH_MAX} 文字までです`
  else if (/\p{Cc}/u.test(input.dishName)) errors.dishName = '料理名に、使えない文字が入っています'
  if (input.body === '') errors.body = '感想を入れてください'
  else if ([...input.body].length > BODY_MAX) errors.body = `感想は ${BODY_MAX} 文字までです`
  return errors
}

/** 料理を載せる画面。写真は、次の回で足す。 */
export function ComposePage({ newestId, onPosted, onBack, onExpired }: Props) {
  const [input, setInput] = useState<PostInput>({ dishName: '', body: '' })
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  const [sending, setSending] = useState(false)
  const [asking, setAsking] = useState(false)
  // 前の送信が、載ったかどうか分からないまま終わった
  const [unsure, setUnsure] = useState(false)
  const formRef = useRef<HTMLFormElement>(null)
  const bodyId = useId()

  /**
   * 開いた後に、同じ内容の自分の投稿が増えていれば、前の送信で載っている。
   * 一覧を読めず、確かめられない時は 'unknown'。
   */
  async function alreadyPosted(sent: PostInput): Promise<'yes' | 'no' | 'unknown' | 'logged_out'> {
    const page = await getPosts()
    if (page.status !== 'ok') {
      return page.status === 'logged_out' ? 'logged_out' : 'unknown'
    }
    const found = page.posts.some(
      (post) => post.mine && post.id > newestId && post.dishName === sent.dishName && post.body === sent.body,
    )
    return found ? 'yes' : 'no'
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending) {
      return
    }
    const sent = { dishName: input.dishName.trim(), body: input.body.trim() }
    const found = check(sent)
    setErrors(found)
    setFailure('')
    const first = Object.keys(found)[0]
    if (first) {
      formRef.current?.querySelector<HTMLElement>(`[name="${first}"]`)?.focus()
      return
    }

    setSending(true)
    // 二重に載らないように、送り直す前にも確かめる。確かめられない時は、送らない
    const before = unsure ? await alreadyPosted(sent) : 'no'
    let result: CreateResult
    if (before === 'no') {
      result = await createPost(sent)
    } else {
      result = before === 'yes' ? 'created' : before
    }
    if (result === 'created' || (result === 'unknown' && (await alreadyPosted(sent)) === 'yes')) {
      onPosted()
      return
    }
    // 書いた内容は残す
    setSending(false)
    if (result === 'logged_out') {
      onExpired()
    } else if (result === 'refused') {
      setFailure('投稿できませんでした。料理名と感想を確かめてください')
    } else {
      setUnsure(true)
      setFailure('投稿できたか確かめられませんでした。\n書いた内容は残っています')
    }
  }

  function change(field: keyof PostInput, value: string) {
    setInput((before) => ({ ...before, [field]: value }))
    setErrors((before) => ({ ...before, [field]: undefined }))
    setFailure('')
  }

  function back() {
    if (input.dishName.trim() === '' && input.body.trim() === '') {
      onBack()
    } else {
      setAsking(true)
    }
  }

  return (
    <main className="entry">
      <h1>料理を載せる</h1>
      <form ref={formRef} onSubmit={submit} noValidate>
        <TextField
          label="料理名"
          hint={remaining(input.dishName, DISH_MAX)}
          name="dishName"
          value={input.dishName}
          error={errors.dishName}
          readOnly={sending}
          onChange={(event) => change('dishName', event.target.value)}
        />
        <div className="field">
          <label htmlFor={bodyId}>感想</label>
          <p id={`${bodyId}-hint`} className="field-hint">
            {remaining(input.body, BODY_MAX)}
          </p>
          <textarea
            id={bodyId}
            name="body"
            rows={6}
            placeholder="失敗した話も大歓迎です"
            aria-describedby={errors.body ? `${bodyId}-hint ${bodyId}-error` : `${bodyId}-hint`}
            aria-invalid={errors.body !== undefined}
            value={input.body}
            readOnly={sending}
            onChange={(event) => change('body', event.target.value)}
          />
          {errors.body && (
            <p id={`${bodyId}-error`} className="error" role="alert">
              {errors.body}
            </p>
          )}
        </div>
        {failure && (
          <p className="error entry-failure" role="alert">
            {failure}
          </p>
        )}
        <Button type="submit" look="primary" disabled={sending}>
          {sending ? '送っています…' : unsure ? 'もう一度掲載する' : '掲載する'}
        </Button>
      </form>
      <Button look="link" disabled={sending} onClick={back}>
        やめる
      </Button>
      {asking && (
        <ConfirmDialog
          title="書きかけがあります"
          message="戻ると、書いた内容は消えます"
          confirmLabel="書きかけを消して戻る"
          cancelLabel="続けて書く"
          busy={false}
          failure={null}
          onConfirm={onBack}
          onCancel={() => setAsking(false)}
        />
      )}
    </main>
  )
}
