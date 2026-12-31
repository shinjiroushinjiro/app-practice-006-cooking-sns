package com.example.hinata.announcement;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** 返事の 1 件。pinnedUntil は、固定しない時は null。項目の順は、AnnouncementMapper の SQL の列の順と同じにする。 */
public record Announcement(long id, String body, OffsetDateTime createdAt, LocalDate pinnedUntil) {

	/** うっかり記録に書いても中身が出ないように、番号だけにする。 */
	@Override
	public String toString() {
		return "Announcement[id=" + this.id + "]";
	}

}
