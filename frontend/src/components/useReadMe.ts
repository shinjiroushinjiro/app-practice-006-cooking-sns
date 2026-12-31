import { useEffect } from 'react'
import { getMe, type Me } from '../api/users.ts'

/** 画面を開いた時に、自分のことを読む。返す関数は、読めていない時だけ読み直す */
export function useReadMe(me: Me | null, onMe: (me: Me) => void) {
  async function read() {
    const result = await getMe()
    if (result.status === 'ok') {
      onMe(result.profile)
    }
  }

  // 開いた時に 1 回だけ読む
  useEffect(() => {
    read()
    // oxlint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  return () => {
    if (me === null) read()
  }
}
