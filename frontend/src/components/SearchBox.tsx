import { useState, type SubmitEvent } from 'react'
import { remaining } from '../pages/postRules.ts'

const WORD_MAX = 50

type Props = {
  /** 今探している言葉。探していない時は空 */
  word: string
  /** 前後の空白を除いた言葉を渡す。空なら全部の一覧 */
  onSearch: (word: string) => void
}

/** 「キーワードで探す」の欄。打っている間は探さず、「探す」か Enter で探す */
export function SearchBox({ word, onSearch }: Props) {
  const [input, setInput] = useState(word)
  const { hint, over } = remaining(input, WORD_MAX)

  function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!over) onSearch(input.trim())
  }

  return (
    <form className="find" role="search" onSubmit={submit}>
      <div className="find-row">
        <input
          type="search"
          enterKeyHint="search"
          placeholder="キーワードで探す"
          aria-label="キーワードで探す（料理名と感想）"
          aria-describedby={over ? 'find-error' : undefined}
          aria-invalid={over}
          autoComplete="off"
          value={input}
          onChange={(event) => setInput(event.target.value)}
        />
        <button type="submit" disabled={over}>
          探す
        </button>
      </div>
      {over && (
        <p id="find-error" className="error" role="alert">
          {hint}
        </p>
      )}
    </form>
  )
}
