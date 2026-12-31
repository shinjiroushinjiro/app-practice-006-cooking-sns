import { useRef, useState, type SubmitEvent } from 'react'
import { login, type LoginInput } from '../api/auth.ts'
import { Button } from '../components/Button.tsx'
import { EntryHeader } from '../components/EntryHeader.tsx'
import { PasswordToggle } from '../components/PasswordToggle.tsx'
import { TextField } from '../components/TextField.tsx'
import { tidy } from './registerRules.ts'

type Errors = Partial<Record<keyof LoginInput, string>>

const failureTexts = {
  login_failed: 'ID かパスワードが違います',
  account_suspended: 'この ID は、今は使えません。先生に確かめてください',
  account_locked: 'しばらく待ってから、もう一度お試しください',
  not_connected: 'つながりませんでした。もう一度お試しください',
  server_failed: 'ログインできませんでした。しばらく待ってから、もう一度お試しください',
}

type Props = {
  /** 使っている途中でログインが切れた時の説明 */
  notice?: string
  onLoggedIn: (accessToken: string) => void
  /** 無い時は、登録へのリンクを出さない */
  onRegister?: () => void
}

export function LoginPage({ notice, onLoggedIn, onRegister }: Props) {
  const [input, setInput] = useState<LoginInput>({ loginId: '', password: '' })
  const [errors, setErrors] = useState<Errors>({})
  const [failure, setFailure] = useState('')
  const [sending, setSending] = useState(false)
  const [passwordShown, setPasswordShown] = useState(false)
  const formRef = useRef<HTMLFormElement>(null)

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending) {
      return
    }
    const tidied = { loginId: tidy('loginId', input.loginId), password: input.password }
    const found: Errors = {}
    if (tidied.loginId === '') found.loginId = 'ログイン ID を入れてください'
    if (tidied.password === '') found.password = 'パスワードを入れてください'
    setInput(tidied)
    setErrors(found)
    setFailure('')
    const first = Object.keys(found)[0]
    if (first) {
      formRef.current?.querySelector<HTMLInputElement>(`input[name="${first}"]`)?.focus()
      return
    }

    setSending(true)
    const result = await login(tidied)
    if (result.ok) {
      onLoggedIn(result.accessToken)
      return
    }
    // 断られても、入力した物は残す
    setSending(false)
    setFailure(failureTexts[result.reason])
  }

  function fieldProps(field: keyof LoginInput) {
    return {
      name: field,
      value: input[field],
      error: errors[field],
      readOnly: sending,
      autoCapitalize: 'none',
      autoCorrect: 'off',
      spellCheck: false,
      onChange: (event: { target: { value: string } }) => {
        const { value } = event.target
        setInput((before) => ({ ...before, [field]: value }))
        setErrors((before) => ({ ...before, [field]: undefined }))
        setFailure('')
      },
    }
  }

  return (
    <main className="entry">
      <EntryHeader />
      <h1>ログイン画面</h1>
      {notice && (
        <p className="entry-notice" role="alert">
          {notice}
        </p>
      )}
      <form ref={formRef} onSubmit={submit} noValidate>
        <TextField label="ログイン ID" hint="登録の時に決めた、半角の英数字" autoComplete="username" {...fieldProps('loginId')} />
        <TextField
          label="パスワード"
          hint="登録の時に決めたパスワード"
          type={passwordShown ? 'text' : 'password'}
          autoComplete="current-password"
          {...fieldProps('password')}
        />
        <PasswordToggle shown={passwordShown} onChange={setPasswordShown} />
        {failure && (
          <p className="error entry-failure" role="alert">
            {failure}
          </p>
        )}
        <Button type="submit" look="primary" disabled={sending}>
          {sending ? '送っています…' : 'ログインする'}
        </Button>
      </form>
      <p className="entry-help">ID やパスワードを忘れた時は、先生に伝えてください</p>
      {onRegister && (
        <Button look="link" onClick={onRegister}>
          はじめての人は登録へ
        </Button>
      )}
    </main>
  )
}
