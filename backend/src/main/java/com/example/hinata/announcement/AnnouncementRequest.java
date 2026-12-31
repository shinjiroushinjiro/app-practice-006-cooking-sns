package com.example.hinata.announcement;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 送られてくるお知らせと、入力の決まり（要件定義書の 5 章）。数え方と使える文字は、投稿の感想（PostRequest）と同じ。
 * 書いた人は、ここでは受け取らない。
 */
public record AnnouncementRequest(
		@NotNull @Pattern(regexp = "(?s)(?=.*[^\\p{Z}\\p{C}])(?:[^\\p{Cc}\\p{Cs}]|\\n|\\t){1,500}") String body,
		// 固定しない時は null。日付の型で受け取ると、空の文字が null になり、日付の入れ忘れに気づけない
		@Pattern(regexp = "[0-9]{4}-[0-9]{2}-[0-9]{2}") String pinnedUntil) {

	public AnnouncementRequest {
		body = (body == null) ? null : body.replace("\r\n", "\n").strip();
	}

	/** うっかり記録に書いても中身が出ないように、文字にした時は隠す。 */
	@Override
	public String toString() {
		return "AnnouncementRequest[(隠した)]";
	}

}
