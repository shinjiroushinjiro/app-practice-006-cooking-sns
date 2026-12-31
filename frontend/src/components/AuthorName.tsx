import { Avatar } from './Avatar.tsx'

/** 投稿やコメントを書いた人 */
export type Author = {
  authorId: number
  authorName: string
  /** 自分が書いた物 */
  mine: boolean
}

type Props = {
  author: Author
  /** 押した時。その人のページを見ている時は渡さない（押せない文字にする） */
  onOpen?: () => void
}

/** アイコンと名前。押すと、その人のページを開く */
export function AuthorName({ author, onOpen }: Props) {
  const content = (
    <>
      <Avatar userId={author.authorId} />
      <span className="card-name">{author.authorName}</span>
    </>
  )
  if (!onOpen) {
    return <div className="card-author">{content}</div>
  }
  return (
    <button type="button" className="card-author" onClick={onOpen}>
      {content}
      <span className="visually-hidden">のページ</span>
    </button>
  )
}
