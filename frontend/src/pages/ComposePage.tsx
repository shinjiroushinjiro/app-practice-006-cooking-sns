import { useEffect, useId, useRef, useState, type SubmitEvent } from 'react'
import { useBlocker } from 'react-router'
import { createPost, getPosts, type CreateResult, type PostInput } from '../api/posts.ts'
import { Button } from '../components/Button.tsx'
import { ConfirmDialog } from '../components/ConfirmDialog.tsx'
import { MAX_PHOTOS, PhotoPicker, type PickedPhoto } from '../components/PhotoPicker.tsx'
import { TextField } from '../components/TextField.tsx'
import { shrink } from '../photo.ts'

const DISH_MAX = 50
const BODY_MAX = 500

type Errors = Partial<Record<keyof PostInput, string>>

type Props = {
  /** この画面を開いた時の、一番新しい投稿の番号 */
  newestId: number
  /** ログインが切れて、この画面を隠している */
  expired: boolean
  /** 投稿できた時 */
  onPosted: () => void
  /** 前の画面へ戻る。書きかけがある時は、下の確認の窓で止める */
  onClose: () => void
  onExpired: () => void
}

/** 文字数は、API と同じく code point で数える（絵文字 1 つは 1 文字） */
function remaining(value: string, max: number) {
  const left = max - [...value.trim()].length
  return left >= 0
    ? { hint: `あと ${left} 文字`, over: false }
    : { hint: `${-left} 文字多いです。短くしてください`, over: true }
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

/** 料理を載せる画面 */
export function ComposePage({ newestId, expired, onPosted, onClose, onExpired }: Props) {
  const [input, setInput] = useState<PostInput>({ dishName: '', body: '' })
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  const [sending, setSending] = useState(false)
  // 前の送信が、載ったかどうか分からないまま終わった
  const [unsure, setUnsure] = useState(false)
  const [photos, setPhotos] = useState<PickedPhoto[]>([])
  const [photoError, setPhotoError] = useState('')
  // 選んだ写真を小さくしている間
  const [preparing, setPreparing] = useState(false)
  const formRef = useRef<HTMLFormElement>(null)
  const bodyId = useId()

  // 画面を閉じる時に、選んだ写真の表示用の URL を捨てる
  const photosRef = useRef(photos)
  useEffect(() => {
    photosRef.current = photos
  }, [photos])
  useEffect(() => () => photosRef.current.forEach((photo) => URL.revokeObjectURL(photo.url)), [])

  // 書きかけがある時は、「やめる」もブラウザーの「戻る」も、いったん止める。投稿できた後は止めない
  const posted = useRef(false)
  const dirty = preparing || input.dishName.trim() !== '' || input.body.trim() !== '' || photos.length > 0
  const blocker = useBlocker(() => dirty && !posted.current)
  // 送っている間と、ログインの欄を出している間は、聞かずにこの画面に残る
  // （隠れた画面で確認の窓を開くと、見えないまま、何も押せなくなる）
  const asking = blocker.state === 'blocked' && !sending && !expired
  useEffect(() => {
    if (blocker.state === 'blocked' && (sending || expired)) {
      blocker.reset()
    }
  }, [blocker, sending, expired])

  async function pick(files: File[]) {
    setPreparing(true)
    setFailure('')
    let message = files.length > MAX_PHOTOS - photos.length ? `写真は ${MAX_PHOTOS} 枚までです` : ''
    const added: PickedPhoto[] = []
    // 使えない写真があっても、ほかの写真は残す
    for (const file of files.slice(0, MAX_PHOTOS - photos.length)) {
      const result = await shrink(file)
      if (result.ok) {
        added.push({ blob: result.blob, url: URL.createObjectURL(result.blob) })
      } else {
        message = result.message
      }
    }
    setPhotos((before) => [...before, ...added])
    setPhotoError(message)
    setPreparing(false)
  }

  function remove(photo: PickedPhoto) {
    URL.revokeObjectURL(photo.url)
    setPhotos((before) => before.filter((other) => other !== photo))
    setPhotoError('')
    setFailure('')
  }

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
      (post) =>
        post.mine &&
        post.id > newestId &&
        post.dishName === sent.dishName &&
        post.body === sent.body &&
        post.imageIds.length === photos.length,
    )
    return found ? 'yes' : 'no'
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending || preparing) {
      return
    }
    const sent = { dishName: input.dishName.trim(), body: input.body.trim() }
    const found = check(sent)
    setErrors(found)
    setFailure('')
    if (photos.length === 0) {
      setPhotoError('写真を 1 枚以上選んでください')
      formRef.current?.querySelector<HTMLElement>('.pic-add')?.focus()
      return
    }
    setPhotoError('')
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
      result = await createPost(
        sent,
        photos.map((photo) => photo.blob),
      )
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
      setFailure('投稿できませんでした。\n写真と料理名と感想を確かめてください')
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

  const bodyLeft = remaining(input.body, BODY_MAX)

  return (
    <main className="entry compose">
      <h1>料理を載せる</h1>
      <form ref={formRef} onSubmit={submit} noValidate>
        <PhotoPicker
          photos={photos}
          error={photoError}
          disabled={sending || preparing}
          onPick={pick}
          onRemove={remove}
        />
        <TextField
          label="料理名"
          {...remaining(input.dishName, DISH_MAX)}
          name="dishName"
          value={input.dishName}
          error={errors.dishName}
          readOnly={sending}
          onChange={(event) => change('dishName', event.target.value)}
        />
        <div className="field">
          <label htmlFor={bodyId}>感想</label>
          <p id={`${bodyId}-hint`} className={bodyLeft.over ? 'field-hint over' : 'field-hint'}>
            {bodyLeft.hint}
          </p>
          <textarea
            id={bodyId}
            name="body"
            rows={6}
            placeholder="失敗した話も大歓迎です"
            aria-describedby={errors.body ? `${bodyId}-hint ${bodyId}-error` : `${bodyId}-hint`}
            aria-invalid={bodyLeft.over || errors.body !== undefined}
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
        <Button type="submit" look="primary" disabled={sending || preparing}>
          {sending ? '送っています…' : preparing ? '写真を準備しています…' : unsure ? 'もう一度掲載する' : '掲載する'}
        </Button>
      </form>
      <Button look="link" disabled={sending} onClick={onClose}>
        やめる
      </Button>
      <div className="compose-note">
        <strong>載せる前に、確かめてください</strong>
        <ul>
          <li>載せた後は、写真を変えられません</li>
          <li>顔や住所など、人に見られたくない物は、載せないでください</li>
        </ul>
      </div>
      {asking && (
        <ConfirmDialog
          title="書きかけがあります"
          message="戻ると、書いた内容は消えます"
          confirmLabel="書きかけを消して戻る"
          cancelLabel="続けて書く"
          discards
          busy={false}
          failure={null}
          onConfirm={() => blocker.proceed?.()}
          onCancel={() => blocker.reset?.()}
        />
      )}
    </main>
  )
}
