import { useEffect, useId, useRef, useState, type SubmitEvent } from 'react'
import { createAnnouncement, getAnnouncements, type AnnouncementInput, type AnnounceResult } from '../api/announcements.ts'
import { Button } from '../components/Button.tsx'
import { LeaveConfirm } from '../components/LeaveConfirm.tsx'
import { TextField } from '../components/TextField.tsx'
import { todayInJapan } from '../dateText.ts'
import { BODY_MAX, remaining } from './postRules.ts'

type Props = {
  /** この画面を開いた時の、一番新しいお知らせの番号。分からない時は undefined（開いた時に読む） */
  newestId: number | undefined
  /** ログインが切れて、この画面を隠している */
  expired: boolean
  onPosted: () => void
  /** 前の画面へ戻る。書きかけがある時は、確認の窓で止まる */
  onClose: () => void
  onExpired: () => void
}

type Errors = { body?: string; date?: string }

/** お知らせを書く画面。書けるのは先生だけ（API が確かめる） */
export function AnnouncementComposePage({ newestId, expired, onPosted, onClose, onExpired }: Props) {
  const [body, setBody] = useState('')
  const [pins, setPins] = useState(false)
  const [date, setDate] = useState('')
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  const [sending, setSending] = useState(false)
  // 前の送信が、載ったかどうか分からないまま終わった
  const [unsure, setUnsure] = useState(false)
  const formRef = useRef<HTMLFormElement>(null)
  const posted = useRef(false)
  const bodyId = useId()
  const left = remaining(body, BODY_MAX)

  // 送る前の、一番新しいお知らせの番号。まだ読めていない時は null（分からないまま送らない）
  const newest = useRef(newestId ?? null)
  useEffect(() => {
    if (newest.current === null) readNewest()
  }, [])

  async function readNewest() {
    const page = await getAnnouncements()
    // 先に読めた番号を残す（遅れて届いた返事には、送ったお知らせが入っていることがある）
    if (page.status === 'ok') {
      newest.current ??= Math.max(0, page.pinned[0]?.id ?? 0, page.announcements[0]?.id ?? 0)
    }
    return page.status
  }

  /** 開いた後に、同じ内容のお知らせが増えていれば、前の送信で載っている。確かめられない時は 'unknown' */
  async function alreadyPosted(sent: AnnouncementInput): Promise<'yes' | 'no' | 'unknown' | 'logged_out'> {
    const page = await getAnnouncements()
    if (page.status !== 'ok') {
      return page.status === 'logged_out' ? 'logged_out' : 'unknown'
    }
    const found = [...page.pinned, ...page.announcements].some(
      (each) =>
        each.id > (newest.current ?? 0) && each.body === sent.body && each.pinnedUntil === sent.pinnedUntil,
    )
    return found ? 'yes' : 'no'
  }

  function check(sent: AnnouncementInput): Errors {
    const found: Errors = {}
    if (sent.body === '') found.body = 'お知らせを入れてください'
    else if (left.over) found.body = `お知らせは ${BODY_MAX} 文字までです`
    if (sent.pinnedUntil === '') found.date = '日付を選んでください'
    // 年が 5 桁以上の日付も、文字の長さで断る
    else if (sent.pinnedUntil !== null && (sent.pinnedUntil.length !== 10 || sent.pinnedUntil < todayInJapan())) {
      found.date = '今日か、今日より後の日付を選んでください'
    }
    return found
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending) {
      return
    }
    const sent = { body: body.trim(), pinnedUntil: pins ? date : null }
    const found = check(sent)
    setErrors(found)
    setFailure('')
    const first = Object.keys(found)[0]
    if (first) {
      formRef.current?.querySelector<HTMLElement>(`[name="${first}"]`)?.focus()
      return
    }

    setSending(true)
    const read = newest.current === null ? await readNewest() : 'ok'
    if (read !== 'ok') {
      setSending(false)
      if (read === 'logged_out') onExpired()
      else setFailure('つながりませんでした。\n書いた内容は残っています')
      return
    }
    // 二重に載らないように、送り直す前にも確かめる。確かめられない時は、送らない
    const before = unsure ? await alreadyPosted(sent) : 'no'
    let result: AnnounceResult
    if (before === 'no') {
      result = await createAnnouncement(sent)
    } else {
      result = before === 'yes' ? 'created' : before
    }
    if (result === 'created' || (result === 'unknown' && (await alreadyPosted(sent)) === 'yes')) {
      posted.current = true
      onPosted()
      return
    }
    // 書いた内容は残す
    setSending(false)
    if (result === 'logged_out') {
      onExpired()
    } else if (result === 'refused') {
      setFailure('掲載できませんでした。\nお知らせの文と日付を確かめてください')
    } else if (result === 'not_teacher') {
      setFailure('お知らせを書けるのは、先生だけです')
    } else {
      setUnsure(true)
      setFailure('掲載できたか確かめられませんでした。\n書いた内容は残っています')
    }
  }

  return (
    <main className="entry compose">
      <h1>お知らせを書く</h1>
      <form ref={formRef} onSubmit={submit} noValidate>
        <div className="field">
          <label htmlFor={bodyId}>お知らせ</label>
          <p id={`${bodyId}-hint`} className={left.over ? 'field-hint over' : 'field-hint'}>
            {left.hint}
          </p>
          <textarea
            id={bodyId}
            name="body"
            rows={6}
            aria-describedby={errors.body ? `${bodyId}-hint ${bodyId}-error` : `${bodyId}-hint`}
            aria-invalid={left.over || errors.body !== undefined}
            value={body}
            readOnly={sending}
            onChange={(event) => {
              setBody(event.target.value)
              setErrors((before) => ({ ...before, body: undefined }))
              setFailure('')
            }}
          />
          {errors.body && (
            <p id={`${bodyId}-error`} className="error" role="alert">
              {errors.body}
            </p>
          )}
        </div>
        <label className="check-row">
          <input
            type="checkbox"
            checked={pins}
            disabled={sending}
            onChange={(event) => {
              setPins(event.target.checked)
              setErrors((before) => ({ ...before, date: undefined }))
              setFailure('')
            }}
          />
          上に固定する
        </label>
        {pins && (
          <TextField
            label="いつまで上に出しますか"
            hint="選んだ日の終わりまで、上に出ます"
            type="date"
            name="date"
            min={todayInJapan()}
            max="9999-12-31"
            value={date}
            error={errors.date}
            readOnly={sending}
            onChange={(event) => {
              setDate(event.target.value)
              setErrors((before) => ({ ...before, date: undefined }))
              setFailure('')
            }}
          />
        )}
        {failure && (
          <p className="error entry-failure" role="alert">
            {failure}
          </p>
        )}
        <Button type="submit" look="primary" disabled={sending}>
          {sending ? '送っています…' : unsure ? 'もう一度掲載する' : '掲載する'}
        </Button>
      </form>
      <Button look="link" disabled={sending} onClick={onClose}>
        やめる
      </Button>
      <div className="compose-note">
        <strong>載せる前に、確かめてください</strong>
        <ul>
          <li>載せた後は、文も日付も変えられません</li>
        </ul>
      </div>
      <LeaveConfirm dirty={body.trim() !== '' || date !== ''} done={posted} holding={sending || expired} />
    </main>
  )
}
