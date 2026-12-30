import { useEffect, useState } from 'react'
import { refresh, type RefreshResult } from './api/auth.ts'
import { setAccessToken } from './api/session.ts'
import { ComposePage } from './pages/ComposePage.tsx'
import { HomePage } from './pages/HomePage.tsx'
import { LoadingPage } from './pages/LoadingPage.tsx'
import { LoginPage } from './pages/LoginPage.tsx'
import { RegisterPage } from './pages/RegisterPage.tsx'

type Screen = 'loading' | 'unreachable' | 'login' | 'register' | 'home' | 'compose'

function App() {
  const [screen, setScreen] = useState<Screen>('loading')
  // 使っている途中でログインが切れた。今の画面は残したまま、ログインの欄を出す
  const [expired, setExpired] = useState(false)
  const [newestId, setNewestId] = useState(0)

  function enter(token: string) {
    setAccessToken(token)
    setScreen('home')
  }

  function leave() {
    setAccessToken(null)
    setScreen('login')
  }

  function apply(result: RefreshResult) {
    if (result.status === 'logged_in') {
      enter(result.accessToken)
    } else {
      setScreen(result.status === 'logged_out' ? 'login' : 'unreachable')
    }
  }

  // 開いた時に 1 回、Cookie の refresh token でログインしたままかを調べる
  useEffect(() => {
    refresh().then(apply)
  }, [])

  function retry() {
    setScreen('loading')
    refresh().then(apply)
  }

  function compose(newest: number) {
    setNewestId(newest)
    setScreen('compose')
    window.scrollTo(0, 0)
  }

  function home() {
    setScreen('home')
    window.scrollTo(0, 0)
  }

  function current() {
    switch (screen) {
      case 'login':
        return <LoginPage onLoggedIn={enter} onRegister={() => setScreen('register')} />
      case 'register':
        return <RegisterPage onRegistered={enter} onLogin={() => setScreen('login')} />
      case 'home':
        return <HomePage onCompose={compose} onExpired={() => setExpired(true)} onLoggedOut={leave} />
      case 'compose':
        return (
          <ComposePage newestId={newestId} onPosted={home} onBack={home} onExpired={() => setExpired(true)} />
        )
      default:
        return <LoadingPage failed={screen === 'unreachable'} onRetry={retry} />
    }
  }

  return (
    <>
      {expired && (
        <LoginPage
          onLoggedIn={(token) => {
            // 書いた内容を残すため、画面は移さない
            setAccessToken(token)
            setExpired(false)
          }}
          onRegister={() => {
            setExpired(false)
            setScreen('register')
          }}
        />
      )}
      <div hidden={expired}>{current()}</div>
    </>
  )
}

export default App
