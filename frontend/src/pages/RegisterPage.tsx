import { useRef, useState, type SubmitEvent } from 'react'
import { register, type RegisterInput } from '../api/auth.ts'
import logo from '../assets/hinata-logo-small.png'
import { Button } from '../components/Button.tsx'
import { TextField } from '../components/TextField.tsx'
import { fieldNames, findProblem, tidy, type FieldName } from './registerRules.ts'

type Errors = Partial<Record<FieldName, string>>

const empty: RegisterInput = { inviteCode: '', name: '', loginId: '', password: '' }

export function RegisterPage({ onRegistered }: { onRegistered: (accessToken: string) => void }) {
  const [input, setInput] = useState(empty)
  const [errors, setErrors] = useState<Errors>({})
  // どの欄のせいでもない失敗（通信が切れた、サーバーの失敗）
  const [failure, setFailure] = useState('')
  const [sending, setSending] = useState(false)
  const [passwordShown, setPasswordShown] = useState(false)
  const [loginNotice, setLoginNotice] = useState(false)
  const formRef = useRef<HTMLFormElement>(null)

  function showErrors(found: Errors) {
    setErrors(found)
    const first = fieldNames.find((field) => found[field])
    if (first) {
      formRef.current?.querySelector<HTMLInputElement>(`input[name="${first}"]`)?.focus()
    }
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (sending) {
      return
    }
    const tidied = { ...input }
    const found: Errors = {}
    for (const field of fieldNames) {
      tidied[field] = tidy(field, input[field])
      const problem = findProblem(field, tidied[field])
      if (problem) {
        found[field] = problem
      }
    }
    setInput(tidied)
    setFailure('')
    showErrors(found)
    if (Object.keys(found).length > 0) {
      return
    }

    setSending(true)
    const result = await register(tidied)
    if (result.ok) {
      onRegistered(result.accessToken)
      return
    }
    // 断られても、入力した物は残す
    setSending(false)
    switch (result.reason) {
      case 'invite_code_unusable':
        showErrors({ inviteCode: 'このコードは使えません。先生に確かめてください' })
        break
      case 'login_id_taken':
        showErrors({ loginId: 'この ID は使われています' })
        break
      case 'not_connected':
        setFailure('つながりませんでした。もう一度お試しください')
        break
      case 'server_failed':
        setFailure('登録できませんでした。しばらく待ってから、もう一度お試しください')
        break
    }
  }

  /** 4 つの欄に共通の動き。送っている間は、送った物と画面がずれないように書き替えを止める。 */
  function fieldProps(field: FieldName) {
    return {
      name: field,
      value: input[field],
      error: errors[field],
      readOnly: sending,
      onChange: (event: { target: { value: string } }) => {
        const { value } = event.target
        setInput((before) => ({ ...before, [field]: value }))
        setErrors((before) => ({ ...before, [field]: undefined }))
      },
      // 次の欄へ移った時に、まちがいを知らせる。空の欄は、まだ書いていないだけなので知らせない
      onBlur: (event: { relatedTarget: EventTarget | null }) => {
        // ボタンを押した時は知らせない。注意の文でボタンの場所がずれて、押せなくなるため
        if (event.relatedTarget instanceof HTMLButtonElement) {
          return
        }
        const value = tidy(field, input[field])
        if (value !== '' && !sending) {
          setInput((before) => ({ ...before, [field]: value }))
          const problem = findProblem(field, value)
          if (problem) {
            setErrors((before) => ({ ...before, [field]: problem }))
          }
        }
      },
    }
  }

  return (
    <main className="entry">
      <img className="entry-logo" src={logo} width={104} height={120} alt="ひなた料理教室（架空）" />
      <p className="entry-manners">人を傷つける言葉に気をつけましょう</p>
      <h1>登録</h1>
      <form ref={formRef} onSubmit={submit} noValidate>
        <TextField
          label="招待コード"
          hint="先生から聞いた 8 文字"
          autoComplete="off"
          autoCapitalize="characters"
          autoCorrect="off"
          spellCheck={false}
          {...fieldProps('inviteCode')}
        />
        <TextField
          label="名前"
          hint="みんなに見える名前。20 文字まで"
          autoComplete="nickname"
          {...fieldProps('name')}
        />
        <TextField
          label="ログイン ID"
          hint="自分で決める。半角の英数字 3〜20 文字"
          autoComplete="username"
          autoCapitalize="none"
          autoCorrect="off"
          spellCheck={false}
          {...fieldProps('loginId')}
        />
        {/* 見せている間も、つづりの確認などで外に送られないように、spellCheck を切る */}
        <TextField
          label="パスワード"
          hint="自分で決める。半角の英数字と記号 8〜64 文字"
          type={passwordShown ? 'text' : 'password'}
          autoComplete="new-password"
          autoCapitalize="none"
          autoCorrect="off"
          spellCheck={false}
          {...fieldProps('password')}
        />
        <Button onClick={() => setPasswordShown(!passwordShown)}>
          {passwordShown ? 'パスワードを隠す' : 'パスワードを表示'}
        </Button>
        {failure && (
          <p className="error entry-failure" role="alert">
            {failure}
          </p>
        )}
        <Button type="submit" look="primary" disabled={sending}>
          {sending ? '送っています…' : '登録する'}
        </Button>
      </form>
      <Button look="link" onClick={() => setLoginNotice(true)}>
        登録が済んでいる人はログインへ
      </Button>
      {loginNotice && <p role="status">開発中です</p>}
    </main>
  )
}
