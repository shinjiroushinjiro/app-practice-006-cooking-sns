import logo from '../assets/hinata-logo-small.png'

/** 読み込み・ログイン・登録の画面の一番上。注意の文（要件定義書の F10）は、読み込み画面だけに出す。 */
export function EntryHeader({ showManners = false }: { showManners?: boolean }) {
  return (
    <>
      <div className="logo-circle">
        <img src={logo} width={130} height={150} alt="ひなた料理教室（架空）" />
      </div>
      {showManners && <p className="entry-manners">人を傷つける言葉に気をつけましょう</p>}
    </>
  )
}
