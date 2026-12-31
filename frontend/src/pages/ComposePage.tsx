import { useEffect, useRef, useState, type SubmitEvent } from 'react'
import { createPost, getPosts, type CreateResult, type PostInput } from '../api/posts.ts'
import { Button } from '../components/Button.tsx'
import { forgetLists } from '../components/keptLists.ts'
import { LeaveConfirm } from '../components/LeaveConfirm.tsx'
import { MAX_PHOTOS, PhotoPicker, type PickedPhoto } from '../components/PhotoPicker.tsx'
import { PostFields } from '../components/PostFields.tsx'
import { PHOTO_SIDE, shrink } from '../photo.ts'
import { checkPost, trimPost, type PostErrors } from './postRules.ts'

type Props = {
  /** この画面を開いた時の、一番新しい投稿の番号。分からない時は undefined（開いた時に読む） */
  newestId: number | undefined
  /** ログインが切れて、この画面を隠している */
  expired: boolean
  /** 投稿できた時 */
  onPosted: () => void
  /** 前の画面へ戻る。書きかけがある時は、確認の窓で止まる */
  onClose: () => void
  onExpired: () => void
}

/** 料理を載せる画面 */
export function ComposePage({ newestId, expired, onPosted, onClose, onExpired }: Props) {
  const [input, setInput] = useState<PostInput>({ dishName: '', body: '' })
  const [errors, setErrors] = useState<PostErrors>({})
  const [failure, setFailure] = useState('')
  const [sending, setSending] = useState(false)
  // 前の送信が、載ったかどうか分からないまま終わった
  const [unsure, setUnsure] = useState(false)
  const [photos, setPhotos] = useState<PickedPhoto[]>([])
  const [photoError, setPhotoError] = useState('')
  // 選んだ写真を小さくしている間
  const [preparing, setPreparing] = useState(false)
  const formRef = useRef<HTMLFormElement>(null)

  // 画面を閉じる時に、選んだ写真の表示用の URL を捨てる
  const photosRef = useRef(photos)
  useEffect(() => {
    photosRef.current = photos
  }, [photos])
  useEffect(() => () => photosRef.current.forEach((photo) => URL.revokeObjectURL(photo.url)), [])

  // 送る前の、一番新しい投稿の番号。まだ読めていない時は null（分からないまま送らない）
  const newest = useRef(newestId ?? null)
  useEffect(() => {
    if (newest.current === null) readNewest()
  }, [])

  async function readNewest() {
    const page = await getPosts()
    // 先に読めた番号を残す（遅れて届いた返事には、送った投稿が入っていることがある）
    if (page.status === 'ok') newest.current ??= page.posts[0]?.id ?? 0
    return page.status
  }

  const posted = useRef(false)
  const dirty = preparing || input.dishName.trim() !== '' || input.body.trim() !== '' || photos.length > 0

  async function pick(files: File[]) {
    setPreparing(true)
    setFailure('')
    let message = files.length > MAX_PHOTOS - photos.length ? `写真は ${MAX_PHOTOS} 枚までです` : ''
    const added: PickedPhoto[] = []
    // 使えない写真があっても、ほかの写真は残す
    for (const file of files.slice(0, MAX_PHOTOS - photos.length)) {
      const result = await shrink(file, PHOTO_SIDE)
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
        post.id > (newest.current ?? 0) &&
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
    const sent = trimPost(input)
    const found = checkPost(sent)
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
    // 番号が無いまま送ると、結果が分からない時に、前に載せた同じ内容の投稿を「載った」と取り違える
    const read = newest.current === null ? await readNewest() : 'ok'
    if (read !== 'ok') {
      setSending(false)
      if (read === 'logged_out') onExpired()
      else setFailure('つながりませんでした。\n書いた内容は残っています')
      return
    }
    forgetLists()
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
        <PostFields input={input} errors={errors} readOnly={sending} onChange={change} />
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
      <LeaveConfirm dirty={dirty} done={posted} holding={sending || expired} />
    </main>
  )
}
