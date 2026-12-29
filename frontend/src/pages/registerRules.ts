import type { RegisterInput } from '../api/auth.ts'

// 入力の決まり（要件定義書の 5 章）。同じ決まりを、API の RegisterRequest.java でも確かめる

export type FieldName = keyof RegisterInput

/** 画面に並ぶ順番。まちがいがある時は、一番上の欄へ案内する。 */
export const fieldNames: FieldName[] = ['inviteCode', 'name', 'loginId', 'password']

/** 送る前に整える。前後の空白を除き、招待コードと ID は、全角で打っても半角に直す。 */
export function tidy(field: FieldName, value: string): string {
  if (field === 'password') {
    return value
  }
  return (field === 'name' ? value : value.normalize('NFKC')).trim()
}

/** 決まりに合わない時は、直し方の文を返す。合う時は undefined。 */
export function findProblem(field: FieldName, value: string): string | undefined {
  switch (field) {
    case 'inviteCode':
      if (value === '') return '招待コードを入れてください'
      if (value.length !== 8) return '招待コードは 8 文字です'
      return undefined
    case 'name':
      if (!/[^\p{Z}\p{C}]/u.test(value)) return '名前を入れてください'
      if ([...value].length > 20) return '名前は 20 文字までにしてください'
      if (/[\p{Cc}\p{Cs}]/u.test(value)) return '名前に使えない文字が入っています'
      return undefined
    case 'loginId':
      if (value === '') return 'ログイン ID を入れてください'
      if (!/^[A-Za-z0-9]{3,20}$/.test(value)) return 'ログイン ID は、半角の英数字 3〜20 文字にしてください'
      return undefined
    case 'password':
      if (value === '') return 'パスワードを入れてください'
      if (!/^[!-~]+$/.test(value)) return 'パスワードは、半角の英数字と記号だけにしてください（空白は使えません）'
      if (value.length < 8 || value.length > 64) return 'パスワードは 8〜64 文字にしてください'
      return undefined
  }
}
