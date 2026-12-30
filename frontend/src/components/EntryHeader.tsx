import logo from '../assets/hinata-logo-small.png'

/** 読み込み・ログイン・登録の画面の一番上。ロゴと注意の文（要件定義書の F10）。 */
export function EntryHeader() {
  return (
    <>
      <img className="entry-logo" src={logo} width={104} height={120} alt="ひなた料理教室（架空）" />
      <p className="entry-manners">人を傷つける言葉に気をつけましょう</p>
    </>
  )
}
