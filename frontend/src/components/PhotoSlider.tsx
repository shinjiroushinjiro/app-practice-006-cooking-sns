import { useEffect, useState } from 'react'
import { getImage } from '../api/posts.ts'

/** 写真 1 枚。読めない時は、灰色の枠に文を出す */
function Photo({ id, alt, hidden }: { id: number; alt: string; hidden: boolean }) {
  const [url, setUrl] = useState<string | null>(null)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    let made: string | null = null
    let gone = false
    getImage(id).then((blob) => {
      if (gone) return
      if (blob) {
        made = URL.createObjectURL(blob)
        setUrl(made)
      } else {
        setFailed(true)
      }
    })
    return () => {
      gone = true
      if (made) URL.revokeObjectURL(made)
    }
  }, [id])

  if (failed) {
    return (
      <p className="photo-missing" hidden={hidden}>
        写真を表示できません
      </p>
    )
  }
  if (!url) {
    return <div className="photo-loading" hidden={hidden} />
  }
  return <img className="photo-image" src={url} alt={alt} hidden={hidden} onError={() => setFailed(true)} />
}

/** 投稿の写真。2 枚以上の時は、左右の矢印で切り替える（最後の次は最初に戻る） */
export function PhotoSlider({ imageIds, dishName }: { imageIds: number[]; dishName: string }) {
  const [index, setIndex] = useState(0)
  // 一度見た写真は、読み直さないように残す
  const [seen, setSeen] = useState([0])
  const count = imageIds.length

  function move(step: number) {
    const next = (index + step + count) % count
    setIndex(next)
    setSeen((before) => (before.includes(next) ? before : [...before, next]))
  }

  return (
    <div className="photo">
      {seen.map((at) => (
        <Photo key={imageIds[at]} id={imageIds[at]} alt={`${dishName}の写真 ${at + 1}`} hidden={at !== index} />
      ))}
      {count > 1 && (
        <>
          <button type="button" className="photo-arrow prev" aria-label="前の写真" onClick={() => move(-1)}>
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M14.5 5l-7 7 7 7" />
            </svg>
          </button>
          <button type="button" className="photo-arrow next" aria-label="次の写真" onClick={() => move(1)}>
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M9.5 5l7 7-7 7" />
            </svg>
          </button>
        </>
      )}
    </div>
  )
}
