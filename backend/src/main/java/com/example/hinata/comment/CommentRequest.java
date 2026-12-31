package com.example.hinata.comment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 送られてくるコメントと、入力の決まり（要件定義書の 5 章）。数え方と使える文字は、投稿の感想（PostRequest）と同じ。
 * 書いた人は、ここでは受け取らない。
 */
public record CommentRequest(
		@NotNull @Pattern(regexp = "(?s)(?=.*[^\\p{Z}\\p{C}])(?:[^\\p{Cc}\\p{Cs}]|\\n|\\t){1,200}") String body) {

	public CommentRequest {
		body = (body == null) ? null : body.replace("\r\n", "\n").strip();
	}

	/** うっかり記録に書いても中身が出ないように、文字にした時は隠す。 */
	@Override
	public String toString() {
		return "CommentRequest[(隠した)]";
	}

}
