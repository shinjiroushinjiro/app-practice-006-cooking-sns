import { createContext, use, useEffect, useState } from 'react'
import { createBrowserRouter, Navigate, Outlet, useLocation, useNavigate } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { refresh, type RefreshResult } from './api/auth.ts'
import { setAccessToken } from './api/session.ts'
import { ComposePage } from './pages/ComposePage.tsx'
import { HomePage } from './pages/HomePage.tsx'
import { LoadingPage } from './pages/LoadingPage.tsx'
import { LoginPage } from './pages/LoginPage.tsx'
import { RegisterPage } from './pages/RegisterPage.tsx'

type Auth =
  | { status: 'loading' | 'unreachable' | 'in' }
  /** to は、ログインしていない人を案内する画面 */
  | { status: 'out'; to: '/login' | '/register' }

type Session = {
  auth: Auth
  /** 使っている途中でログインが切れた */
  expired: boolean
  enter: (token: string) => void
  leave: () => void
  expire: () => void
  retry: () => void
}

const SessionContext = createContext<Session>(null!)

/** ログインしているかに合わせて、開ける画面を決める */
function Gate() {
  const { auth, retry } = use(SessionContext)
  const { pathname } = useLocation()

  // 画面が変わったら、一番上から見せる
  useEffect(() => {
    window.scrollTo(0, 0)
  }, [pathname])

  if (auth.status === 'loading' || auth.status === 'unreachable') {
    return <LoadingPage failed={auth.status === 'unreachable'} onRetry={retry} />
  }
  const entry = pathname === '/login' || pathname === '/register'
  // replace にして、「戻る」で案内する前の画面に戻らないようにする
  if (auth.status === 'out' && !entry) {
    return <Navigate to={auth.to} replace />
  }
  if (auth.status === 'in' && entry) {
    return <Navigate to="/" replace />
  }
  return <Outlet />
}

function Login() {
  const { enter } = use(SessionContext)
  const navigate = useNavigate()
  return <LoginPage onLoggedIn={enter} onRegister={() => navigate('/register')} />
}

function Register() {
  const { enter } = use(SessionContext)
  const navigate = useNavigate()
  return <RegisterPage onRegistered={enter} onLogin={() => navigate('/login')} />
}

function Home() {
  const { expire, leave } = use(SessionContext)
  const navigate = useNavigate()
  return (
    <HomePage
      onCompose={(newestId) => navigate('/posts/new', { state: { newestId } })}
      onExpired={expire}
      onLoggedOut={leave}
    />
  )
}

function Compose() {
  const { expired, expire } = use(SessionContext)
  const navigate = useNavigate()
  const location = useLocation()

  function close() {
    // このアプリで最初に開いた画面なら、戻る先が無いので一覧に置き換える
    if (location.key === 'default') {
      navigate('/', { replace: true })
    } else {
      navigate(-1)
    }
  }

  return (
    <ComposePage newestId={location.state?.newestId ?? 0} expired={expired} onClose={close} onExpired={expire} />
  )
}

// 画面ごとの URL。ブラウザーの「戻る」が、アプリの前の画面に戻るようになる
const router = createBrowserRouter([
  {
    element: <Gate />,
    children: [
      { path: '/', element: <Home /> },
      { path: '/posts/new', element: <Compose /> },
      { path: '/login', element: <Login /> },
      { path: '/register', element: <Register /> },
      { path: '*', element: <Navigate to="/" replace /> },
    ],
  },
])

function App() {
  const [auth, setAuth] = useState<Auth>({ status: 'loading' })
  // 使っている途中でログインが切れた。今の画面は残したまま、ログインの欄を出す
  const [expired, setExpired] = useState(false)

  function enter(token: string) {
    setAccessToken(token)
    setExpired(false)
    setAuth({ status: 'in' })
  }

  function out(to: '/login' | '/register') {
    setAccessToken(null)
    setExpired(false)
    setAuth({ status: 'out', to })
  }

  function apply(result: RefreshResult) {
    if (result.status === 'logged_in') {
      enter(result.accessToken)
    } else if (result.status === 'logged_out') {
      out('/login')
    } else {
      setAuth({ status: 'unreachable' })
    }
  }

  // 開いた時に 1 回、Cookie の refresh token でログインしたままかを調べる
  useEffect(() => {
    refresh().then(apply)
  }, [])

  const session: Session = {
    auth,
    expired,
    enter,
    leave: () => out('/login'),
    expire: () => setExpired(true),
    retry: () => {
      setAuth({ status: 'loading' })
      refresh().then(apply)
    },
  }

  return (
    <SessionContext value={session}>
      {expired && (
        // 画面は移さないので、書いた内容は残る
        <LoginPage onLoggedIn={enter} onRegister={() => out('/register')} />
      )}
      <div hidden={expired}>
        <RouterProvider router={router} />
      </div>
    </SessionContext>
  )
}

export default App
