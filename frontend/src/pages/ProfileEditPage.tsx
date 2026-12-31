import { useEffect, useId, useRef, useState, type SubmitEvent } from 'react'
import { getMe, updateMe, type MeResult, type Profile, type ProfileInput } from '../api/users.ts'
import { Button } from '../components/Button.tsx'
import { forgetLists } from '../components/keptLists.ts'
import { LeaveConfirm } from '../components/LeaveConfirm.tsx'
import { TextField } from '../components/TextField.tsx'
import { remaining } from './postRules.ts'
import { findProblem } from './registerRules.ts'

const NAME_MAX = 20
const BIO_MAX = 100

const failureTexts = {
  refused: '保存できませんでした。\n名前と一言を確かめてください',
  unsent: '保存できませんでした。\n書いた内容は残っています',
  other: '別の人でログインしています。\n「やめる」を押して、開き直してください',
  failed: '保存できたか確かめられませんでした。\n書いた内容は残っています',
}

type Errors = Partial<Record<keyof ProfileInput, string>>

type Props = {
  /** ログインが切れて、この画面を隠している */
  expired: boolean
  /** 保存できた時 */
  onSaved: () => void
  /** 前の画面へ戻る。書きかけがある時は、確認の窓で止まる */
  onClose: () => void
  onExpired: (doing: 'reading' | 'writing') => void
}

/** 自分の名前と一言を直す画面。開くたびに今の中身を読む */
export function ProfileEditPage({ expired, onSaved, onClose, onExpired }: Props) {
  const [profile, setProfile] = useState<Profile | null>(null)
  const [state, setState] = useState<'loading' | 'failed'>('loading')

  function apply(result: MeResult) {
    if (result.status === 'ok') {
      setProfile(result.profile)
      return
    }
    setState('failed')
    if (result.status === 'logged_out') {
      onExpired('reading')
    }
  }

  // 開いた時に 1 回だけ読む
  useEffect(() => {
    getMe().then(apply)
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  function load() {
    setState('loading')
    getMe().then(apply)
  }

  return (
    <main className="entry compose">
      <h1>名前と一言を直す</h1>
      {profile ? (
        <ProfileForm
          profile={profile}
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
          <Button look="link" onClick={onClose}>
            戻る
          </Button>
        </>
      )}
    </main>
  )
}

type FormProps = {
  profile: Profile
  expired: boolean
  onSaved: () => void
  onClose: () => void
  onExpired: () => void
}

function ProfileForm({ profile, expired, onSaved, onClose, onExpired }: FormProps) {
  const [input, setInput] = useState<ProfileInput>({ name: profile.name, bio: profile.bio })
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState<keyof typeof failureTexts | null>(null)
  const [sending, setSending] = useState(false)
  const formRef = useRef<HTMLFormElement>(null)
  const saved = useRef(false)
  const bioId = useId()

  const now = { name: input.name.trim(), bio: input.bio.trim() }
  const dirty = now.name !== profile.name || now.bio !== profile.bio
  const bioLeft = remaining(input.bio, BIO_MAX)

  /** 途中で別の人がログインし直した時に、その人の名前を書き換えないように、保存の前に確かめる */
  async function save() {
    const me = await getMe()
    if (me.status !== 'ok') {
      return me.status === 'logged_out' ? 'logged_out' : 'unsent'
    }
    return me.profile.id === profile.id ? updateMe(now) : 'other'
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending) {
      return
    }
    const nameError = findProblem('name', now.name)
    const bioError = bioLeft.over ? `一言は ${BIO_MAX} 文字までです` : undefined
    setErrors({ name: nameError, bio: bioError })
    setFailure(null)
    if (nameError || bioError) {
      formRef.current?.querySelector<HTMLElement>(`[name="${nameError ? 'name' : 'bio'}"]`)?.focus()
      return
    }

    setSending(true)
    forgetLists()
    const result = await save()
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

  function change(field: keyof ProfileInput, value: string) {
    setInput((before) => ({ ...before, [field]: value }))
    setErrors((before) => ({ ...before, [field]: undefined }))
    setFailure(null)
  }

  return (
    <>
      <form ref={formRef} onSubmit={submit} noValidate>
        <TextField
          label="名前"
          {...remaining(input.name, NAME_MAX)}
          name="name"
          autoComplete="off"
          value={input.name}
          error={errors.name}
          readOnly={sending}
          onChange={(event) => change('name', event.target.value)}
        />
        <div className="field">
          <label htmlFor={bioId}>一言（書かなくてもよい）</label>
          <p id={`${bioId}-hint`} className={bioLeft.over ? 'field-hint over' : 'field-hint'}>
            {bioLeft.hint}
          </p>
          <textarea
            id={bioId}
            name="bio"
            rows={3}
            aria-describedby={errors.bio ? `${bioId}-hint ${bioId}-error` : `${bioId}-hint`}
            aria-invalid={bioLeft.over || errors.bio !== undefined}
            value={input.bio}
            readOnly={sending}
            onChange={(event) => change('bio', event.target.value)}
          />
          {errors.bio && (
            <p id={`${bioId}-error`} className="error" role="alert">
              {errors.bio}
            </p>
          )}
        </div>
        {failure && (
          <p className="error entry-failure" role="alert">
            {failureTexts[failure]}
          </p>
        )}
        <Button type="submit" look="primary" disabled={sending}>
          {sending ? '保存しています…' : failure === 'failed' || failure === 'unsent' ? 'もう一度保存する' : '直した内容を保存'}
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
