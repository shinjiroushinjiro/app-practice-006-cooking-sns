package com.example.hinata.comment;

import java.time.OffsetDateTime;

/** 返事の 1 件。mine は、見ている人が書いたかどうか。項目の順は、CommentMapper の SQL の列の順と同じにする。 */
public record Comment(long id, long authorId, String authorName, String body, OffsetDateTime createdAt, boolean mine) {

	/** うっかり記録に書いても中身が出ないように、番号だけにする。 */
	@Override
	public String toString() {
		return "Comment[id=" + this.id + "]";
	}

}
