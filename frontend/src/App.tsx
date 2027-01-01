import { createContext, use, useEffect, useLayoutEffect, useState } from 'react'
import {
  createBrowserRouter,
  Navigate,
  Outlet,
  useLocation,
  useNavigate,
  useNavigationType,
  useParams,
} from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { refresh, type RefreshResult } from './api/auth.ts'
import { forgetIcons } from './api/icons.ts'
import { setAccessToken } from './api/session.ts'
import type { Me } from './api/users.ts'
import { forgetViews } from './api/views.ts'
import type { Author } from './components/AuthorName.tsx'
import { forgetLists, removeKept, spreadChange, updateKept } from './components/keptLists.ts'
import { AnnouncementComposePage } from './pages/AnnouncementComposePage.tsx'
import { AnnouncementsPage } from './pages/AnnouncementsPage.tsx'
import { ComposePage } from './pages/ComposePage.tsx'
import { DetailPage } from './pages/DetailPage.tsx'
import { EditPage } from './pages/EditPage.tsx'
import { HomePage } from './pages/HomePage.tsx'
import { LoadingPage } from './pages/LoadingPage.tsx'
import { LoginPage } from './pages/LoginPage.tsx'
import { MyPage } from './pages/MyPage.tsx'
import { ProfileEditPage } from './pages/ProfileEditPage.tsx'
import { RegisterPage } from './pages/RegisterPage.tsx'
import { UserPage } from './pages/UserPage.tsx'

type Auth = 'loading' | 'unreachable' | 'in' | 'out'

/** 使っている途中でログインが切れた時、何をしていたか */
type Expired = 'reading' | 'writing'

const expiredTexts = {
  reading: 'ログインが切れました。\nもう一度ログインしてください',
  writing: 'ログインが切れました。\n書いた内容は残っています。\nもう一度ログインすると、続きを書けます',
}

type Done = 'posted' | 'saved' | 'announced'

/** 自分のページで出す文。お知らせの掲載は、お知らせの画面だけで知らせる */
const doneTexts = { posted: '掲載しました', saved: '保存しました', announced: null }

type Session = {
  auth: Auth
  /** ログインした回数。ログインし直したことが分かる */
  entered: number
  /** 自分のこと。画面を移っても名前が消えないように覚える。まだ読めていない時は null */
  me: Me | null
  onMe: (me: Me) => void
  /** 使っている途中でログインが切れた。切れていない時は null */
  expired: Expired | null
  /** 掲載や保存をして、前の画面に戻ってきた。戻った画面で知らせる */
  done: Done | null
  enter: (token: string) => void
  leave: () => void
  expire: (doing: Expired) => void
  retry: () => void
  setDone: (done: Done | null) => void
}

const SessionContext = createContext<Session>(null!)

/** ログインしているかに合わせて、開ける画面を決める */
function Gate() {
  const { auth, retry } = use(SessionContext)
  const { pathname } = useLocation()

  // 画面が変わったら、一番上から見せる。詳細から戻った一覧が、この後で元の場所に動かす（useEffect より先に動く）
  useLayoutEffect(() => {
    window.scrollTo(0, 0)
  }, [pathname])

  if (auth === 'loading' || auth === 'unreachable') {
    return <LoadingPage failed={auth === 'unreachable'} onRetry={retry} />
  }
  const entry = pathname === '/login' || pathname === '/register'
  // replace にして、「戻る」で案内する前の画面に戻らないようにする
  if (auth === 'out' && !entry) {
    return <Navigate to="/login" replace />
  }
  if (auth === 'in' && entry) {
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

/** 書いた人のページを開く。自分なら自分のページ。from は、戻るボタンの文を決めるため */
function useOpenAuthor(from: 'list' | 'post') {
  const { setDone } = use(SessionContext)
  const navigate = useNavigate()
  return (author: Author) => {
    setDone(null)
    navigate(author.mine ? '/me' : `/users/${author.authorId}`, { state: { from } })
  }
}

function useBackLabel() {
  return useLocation().state?.from === 'post' ? '投稿に戻る' : '一覧に戻る'
}

function Home() {
  const { entered, me, onMe, done, expire, setDone } = use(SessionContext)
  const navigate = useNavigate()
  const openAuthor = useOpenAuthor('list')
  const { key, search } = useLocation()
  return (
    <HomePage
      // 探すたびに、始めから読み直す。入り直した時も同じ（別の人に、前の人の保存や名前を見せないため）
      key={`${key}-${entered}`}
      // 探す言葉は URL に入れる。詳細から戻った時も、同じ結果を見せるため
      word={(new URLSearchParams(search).get('q') ?? '').trim()}
      onSearch={(word) => {
        setDone(null)
        navigate(word ? `/?${new URLSearchParams({ q: word })}` : '/')
      }}
      me={me}
      onMe={onMe}
      onNews={() => {
        setDone(null)
        navigate('/announcements', { state: { fromHome: true } })
      }}
      posted={done === 'posted'}
      onCompose={(newestId) => navigate('/posts/new', { state: { newestId } })}
      onMyPage={() => {
        // 前の「掲載しました」を、自分のページに持ち込まない
        setDone(null)
        navigate('/me')
      }}
      onOpen={(id) => {
        setDone(null)
        navigate(`/posts/${id}`)
      }}
      onAuthor={openAuthor}
      onExpired={() => expire('reading')}
    />
  )
}

function Announcements() {
  const { entered, me, onMe, done, expire, setDone } = use(SessionContext)
  const navigate = useNavigate()
  const fromHome: boolean = useLocation().state?.fromHome ?? false

  function open(path: string) {
    // 前の「掲載しました」を、ほかの画面に持ち込まない
    setDone(null)
    navigate(path)
  }

  return (
    <AnnouncementsPage
      // ログインし直したら読み直す
      key={entered}
      posted={done === 'announced'}
      me={me}
      onMe={onMe}
      onTab={() => {
        if (!fromHome) {
          open('/')
          return
        }
        // 元の一覧に戻る（探した言葉も、読んだ続きも残る）
        setDone(null)
        navigate(-1)
      }}
      onMyPage={() => open('/me')}
      onCompose={(newestId) => navigate('/announcements/new', { state: { newestId } })}
      onExpired={() => expire('reading')}
    />
  )
}

function AnnouncementCompose() {
  const { expired, expire, setDone } = use(SessionContext)
  const newestId: number | undefined = useLocation().state?.newestId
  const close = useClose('/announcements')

  // 前の知らせは、この画面を開いたら消す
  useEffect(() => {
    setDone(null)
  }, [setDone])

  return (
    <AnnouncementComposePage
      newestId={newestId}
      expired={expired !== null}
      onPosted={() => {
        setDone('announced')
        close()
      }}
      onClose={close}
      onExpired={() => expire('writing')}
    />
  )
}

function My() {
  const { entered, done, expire, leave, setDone } = use(SessionContext)
  const navigate = useNavigate()
  const close = useClose()
  const backLabel = useBackLabel()
  const openAuthor = useOpenAuthor('list')
  return (
    <MyPage
      // ログインし直したら読み直す（別の人が入り直した時に、前の人の投稿を残さない）
      key={entered}
      notice={done && doneTexts[done]}
      backLabel={backLabel}
      onEditProfile={() => navigate('/me/edit')}
      onEdit={(id) => navigate(`/posts/${id}/edit`)}
      onOpen={(id) => {
        setDone(null)
        navigate(`/posts/${id}`)
      }}
      onAuthor={openAuthor}
      // この画面から載せるのは、自分の投稿が 0 件の時だけ
      onCompose={() => navigate('/posts/new', { state: { newestId: 0 } })}
      onBack={() => {
        setDone(null)
        close()
      }}
      onExpired={() => expire('reading')}
      onLoggedOut={leave}
    />
  )
}

function User() {
  const { entered, expire } = use(SessionContext)
  const navigate = useNavigate()
  const id = useParams().id
  const close = useClose()
  const backLabel = useBackLabel()
  return (
    <UserPage
      key={`${id}-${entered}`}
      userId={Number(id)}
      backLabel={backLabel}
      onOpen={(postId) => navigate(`/posts/${postId}`)}
      onBack={close}
      onExpired={() => expire('reading')}
    />
  )
}

/** 前の画面へ戻る。このアプリで最初に開いた画面なら、戻る先が無いので、first の画面に置き換える */
function useClose(first = '/') {
  const navigate = useNavigate()
  const { key } = useLocation()
  return () => {
    if (key === 'default') {
      navigate(first, { replace: true })
    } else {
      navigate(-1)
    }
  }
}

function Compose() {
  const { expired, expire, setDone } = use(SessionContext)
  const newestId: number | undefined = useLocation().state?.newestId
  const navigate = useNavigate()
  const close = useClose()

  // 前の「掲載しました」は、この画面を開いたら消す（「やめる」で戻った時に出さない）
  useEffect(() => {
    setDone(null)
  }, [setDone])

  return (
    <ComposePage
      newestId={newestId}
      expired={expired !== null}
      onPosted={() => {
        setDone('posted')
        // 探した結果に戻ると、載せた投稿が見えないので、全部の一覧を開く
        if (newestId === undefined) navigate('/', { replace: true })
        else close()
      }}
      onClose={close}
      onExpired={() => expire('writing')}
    />
  )
}

function Edit() {
  const { expired, expire, setDone } = use(SessionContext)
  const id = useParams().id
  const close = useClose('/me')

  // 前の知らせは、この画面を開いたら消す
  useEffect(() => {
    setDone(null)
  }, [setDone])

  return (
    <EditPage
      key={id}
      postId={Number(id)}
      expired={expired !== null}
      onSaved={() => {
        setDone('saved')
        close()
      }}
      onClose={close}
      onExpired={expire}
    />
  )
}

function ProfileEdit() {
  const { expired, expire, setDone } = use(SessionContext)
  const close = useClose('/me')

  // 前の知らせは、この画面を開いたら消す
  useEffect(() => {
    setDone(null)
  }, [setDone])

  return (
    <ProfileEditPage
      expired={expired !== null}
      onSaved={() => {
        setDone('saved')
        close()
      }}
      onClose={close}
      onExpired={expire}
    />
  )
}

function Detail() {
  const { entered, expired, expire } = use(SessionContext)
  const id = useParams().id
  const close = useClose()
  const openAuthor = useOpenAuthor('post')
  // 一覧のコメントのボタンから開いた時だけ PUSH。「戻る」や再読み込みで開いた時は POP
  const fromButton = useNavigationType() === 'PUSH'
  return (
    <DetailPage
      key={id}
      postId={Number(id)}
      fromButton={fromButton}
      entered={entered}
      expired={expired !== null}
      onChanged={updateKept}
      onSpread={spreadChange}
      onGone={() => removeKept(Number(id))}
      onAuthor={openAuthor}
      onClose={close}
      onExpired={expire}
    />
  )
}

// 「戻る」の時に、ブラウザーが後から画面を動かして、一覧の元の場所からずれないようにする
history.scrollRestoration = 'manual'

// 画面ごとの URL。ブラウザーの「戻る」が、アプリの前の画面に戻るようになる
const router = createBrowserRouter([
  {
    element: <Gate />,
    children: [
      { path: '/', element: <Home /> },
      { path: '/announcements', element: <Announcements /> },
      { path: '/announcements/new', element: <AnnouncementCompose /> },
      { path: '/me', element: <My /> },
      { path: '/me/edit', element: <ProfileEdit /> },
      { path: '/users/:id', element: <User /> },
      { path: '/posts/new', element: <Compose /> },
      { path: '/posts/:id', element: <Detail /> },
      { path: '/posts/:id/edit', element: <Edit /> },
      { path: '/login', element: <Login /> },
      { path: '/register', element: <Register /> },
      { path: '*', element: <Navigate to="/" replace /> },
    ],
  },
])

function App() {
  const [auth, setAuth] = useState<Auth>('loading')
  // 使っている途中でログインが切れた。今の画面は残したまま、ログインの欄を出す
  const [expired, setExpired] = useState<Expired | null>(null)
  const [done, setDone] = useState<Done | null>(null)
  const [entered, setEntered] = useState(0)
  // だれがログインしていた時の物かも覚える（別の人に、前の人の名前や先生のボタンを見せないため）
  const [known, setKnown] = useState<{ entered: number; me: Me } | null>(null)

  function enter(token: string) {
    setAccessToken(token)
    // 別の人が入り直した時に、前の人の一覧を見せない
    forgetLists()
    forgetIcons()
    forgetViews()
    setEntered((count) => count + 1)
    setExpired(null)
    setAuth('in')
  }

  function leave() {
    setAccessToken(null)
    setExpired(null)
    setDone(null)
    setAuth('out')
  }

  function apply(result: RefreshResult) {
    if (result.status === 'logged_in') {
      enter(result.accessToken)
    } else if (result.status === 'logged_out') {
      leave()
    } else {
      setAuth('unreachable')
    }
  }

  // 開いた時に 1 回、Cookie の refresh token でログインしたままかを調べる
  useEffect(() => {
    refresh().then(apply)
  }, [])

  // 下の方を見ていても、ログインが切れた説明が隠れないように、一番上から見せる
  useEffect(() => {
    if (expired) {
      window.scrollTo(0, 0)
    }
  }, [expired])

  const session: Session = {
    auth,
    entered,
    me: known?.entered === entered ? known.me : null,
    onMe: (me) => setKnown({ entered, me }),
    expired,
    done,
    enter,
    leave,
    expire: setExpired,
    retry: () => {
      setAuth('loading')
      refresh().then(apply)
    },
    setDone,
  }

  return (
    <SessionContext value={session}>
      {expired && (
        // 画面は移さないので、書いた内容は残る。登録へ移ると消えるので、そのリンクは出さない
        <LoginPage notice={expiredTexts[expired]} onLoggedIn={enter} />
      )}
      <div hidden={expired !== null}>
        <RouterProvider router={router} />
      </div>
    </SessionContext>
  )
}

export default App
