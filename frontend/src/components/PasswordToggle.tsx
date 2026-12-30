/** 「パスワードを表示する」のチェックボックス。 */
export function PasswordToggle({ shown, onChange }: { shown: boolean; onChange: (shown: boolean) => void }) {
  return (
    // 押した時に入力欄から focus が移ると、注意の文が出て場所がずれ、押せなくなるので、移さない
    <label className="password-toggle" onMouseDown={(event) => event.preventDefault()}>
      <input type="checkbox" checked={shown} onChange={(event) => onChange(event.target.checked)} />
      パスワードを表示する
    </label>
  )
}
