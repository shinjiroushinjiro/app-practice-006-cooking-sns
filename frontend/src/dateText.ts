const yearFormat = new Intl.DateTimeFormat('ja-JP', { timeZone: 'Asia/Tokyo', year: 'numeric' })
const dayFormat = new Intl.DateTimeFormat('ja-JP', { timeZone: 'Asia/Tokyo', month: 'long', day: 'numeric' })
const timeFormat = new Intl.DateTimeFormat('ja-JP', { timeZone: 'Asia/Tokyo', hour: 'numeric', minute: '2-digit' })

/** 日本時間の「12月29日」。今年ではない時は年も付ける */
export function dateText(createdAt: string) {
  const date = new Date(createdAt)
  const year = yearFormat.format(date)
  return year === yearFormat.format(new Date()) ? dayFormat.format(date) : year + dayFormat.format(date)
}

/** 日本時間の「12月29日 18:30」 */
export function dateTimeText(createdAt: string) {
  return `${dateText(createdAt)} ${timeFormat.format(new Date(createdAt))}`
}
