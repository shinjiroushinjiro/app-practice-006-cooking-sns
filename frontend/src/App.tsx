import { useEffect, useState } from 'react'
import { refresh, type RefreshResult } from './api/auth.ts'
import { HomePage } from './pages/HomePage.tsx'
import { LoadingPage } from './pages/LoadingPage.tsx'
import { LoginPage } from './pages/LoginPage.tsx'
import { RegisterPage } from './pages/RegisterPage.tsx'

type Screen = 'loading' | 'unreachable' | 'login' | 'register' | 'home'

function App() {
  const [screen, setScreen] = useState<Screen>('loading')
  // ログインした人を見分ける access token。画面を開いている間だけ覚え、スマホの中には保存しない
  const [, setAccessToken] = useState<string | null>(null)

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

  switch (screen) {
    case 'login':
      return <LoginPage onLoggedIn={enter} onRegister={() => setScreen('register')} />
    case 'register':
      return <RegisterPage onRegistered={enter} onLogin={() => setScreen('login')} />
    case 'home':
      return <HomePage onLoggedOut={leave} />
    default:
      return <LoadingPage failed={screen === 'unreachable'} onRetry={retry} />
  }
}

export default App
