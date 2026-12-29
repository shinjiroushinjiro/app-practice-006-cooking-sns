import { useState } from 'react'
import { HomePage } from './pages/HomePage.tsx'
import { RegisterPage } from './pages/RegisterPage.tsx'

function App() {
  // ログインした人を見分ける札。画面を開いている間だけ覚え、スマホの中には保存しない
  const [accessToken, setAccessToken] = useState<string | null>(null)

  if (accessToken === null) {
    return <RegisterPage onRegistered={setAccessToken} />
  }
  return <HomePage />
}

export default App
