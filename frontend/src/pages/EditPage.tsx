import { useEffect, useRef, useState, type SubmitEvent } from 'react'
import { getOwnPost, updatePost, type OwnPostResult, type Post, type PostInput } from '../api/posts.ts'
import { Button } from '../components/Button.tsx'
import { forgetLists } from '../components/keptLists.ts'
import { LeaveConfirm } from '../components/LeaveConfirm.tsx'
import { PhotoSlider } from '../components/PhotoSlider.tsx'
import { PostFields } from '../components/PostFields.tsx'
import { checkPost, trimPost, type PostErrors } from './postRules.ts'

const failureTexts = {
  refused: '保存できませんでした。\n料理名と感想を確かめてください',
  forbidden: '直せるのは、自分の投稿だけです',
  not_found: 'この投稿は見つかりませんでした',
  failed: '保存できたか確かめられませんでした。\n書いた内容は残っています',
}

type Props = {
  postId: number
  /** ログインが切れて、この画面を隠している */
  expired: boolean
  /** 保存できた時 */
  onSaved: () => void
  /** 前の画面へ戻る。書きかけがある時は、確認の窓で止まる */
  onClose: () => void
  onExpired: (doing: 'reading' | 'writing') => void
}

/** 投稿を直す画面。開くたびに今の中身を読む（前に開いた時の古い文で、上書きしないため） */
export function EditPage({ postId, expired, onSaved, onClose, onExpired }: Props) {
  const [post, setPost] = useState<Post | null>(null)
  const [state, setState] = useState<'loading' | 'ready' | 'failed' | 'not_found'>('loading')

  function apply(result: OwnPostResult) {
    if (result.status === 'ok') {
      setPost(result.post)
      setState('ready')
      return
    }
    setState(result.status === 'not_found' ? 'not_found' : 'failed')
    if (result.status === 'logged_out') {
      onExpired('reading')
    }
  }

  // 開いた時に 1 回だけ読む
  useEffect(() => {
    getOwnPost(postId).then(apply)
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  function load() {
    setState('loading')
    getOwnPost(postId).then(apply)
  }

  return (
    <main className="entry compose">
      <h1>投稿を直す</h1>
      {post ? (
        <EditForm
          post={post}
          expired={expired}
          onSaved={onSaved}
          onClose={onClose}
          onExpired={() => onExpired('writing')}
        />
      ) : (
        <>
          {state === 'loading' && <p role="status">読み込んでいます…</p>}
          {state === 'failed' && (
            <>
              <p className="error entry-failure" role="alert">
                読み込めませんでした
              </p>
              <Button onClick={load}>もう一度</Button>
            </>
          )}
          {state === 'not_found' && (
            <p className="error entry-failure" role="alert">
              {failureTexts.not_found}
            </p>
          )}
          <Button look="link" onClick={onClose}>
            戻る
          </Button>
        </>
      )}
    </main>
  )
}

type FormProps = {
  post: Post
  expired: boolean
  onSaved: () => void
  onClose: () => void
  onExpired: () => void
}

function EditForm({ post, expired, onSaved, onClose, onExpired }: FormProps) {
  const [input, setInput] = useState<PostInput>({ dishName: post.dishName, body: post.body })
  const [errors, setErrors] = useState<PostErrors>({})
  const [failure, setFailure] = useState<keyof typeof failureTexts | null>(null)
  const [sending, setSending] = useState(false)
  const formRef = useRef<HTMLFormElement>(null)
  const saved = useRef(false)

  const now = trimPost(input)
  const dirty = now.dishName !== post.dishName || now.body !== post.body

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending) {
      return
    }
    const found = checkPost(now)
    setErrors(found)
    setFailure(null)
    const first = Object.keys(found)[0]
    if (first) {
      formRef.current?.querySelector<HTMLElement>(`[name="${first}"]`)?.focus()
      return
    }

    setSending(true)
    forgetLists()
    const result = await updatePost(post.id, now)
    if (result === 'saved') {
      saved.current = true
      onSaved()
      return
    }
    // 書いた内容は残す。同じ内容を 2 回送っても結果は同じなので、そのまま送り直せる
    setSending(false)
    if (result === 'logged_out') {
      onExpired()
    } else {
      setFailure(result)
    }
  }

  function change(field: keyof PostInput, value: string) {
    setInput((before) => ({ ...before, [field]: value }))
    setErrors((before) => ({ ...before, [field]: undefined }))
    setFailure(null)
  }

  return (
    <>
      {post.imageIds.length > 0 && <PhotoSlider imageIds={post.imageIds} dishName={post.dishName} />}
      <form ref={formRef} onSubmit={submit} noValidate>
        <PostFields input={input} errors={errors} readOnly={sending} onChange={change} />
        {failure && (
          <p className="error entry-failure" role="alert">
            {failureTexts[failure]}
          </p>
        )}
        <Button type="submit" look="primary" disabled={sending}>
          {sending ? '保存しています…' : failure === 'failed' ? 'もう一度保存する' : '直した内容を保存'}
        </Button>
      </form>
      <Button look="link" disabled={sending} onClick={onClose}>
        やめる
      </Button>
      {/* 直していなくても、送っている間は止める（保存の後に、もう 1 つ前の画面まで戻らないため） */}
      <LeaveConfirm dirty={dirty || sending} done={saved} holding={sending || expired} />
    </>
  )
}
