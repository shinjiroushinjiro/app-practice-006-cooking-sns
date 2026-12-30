package com.example.hinata.post;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 投稿の画面から送られてくる物と、入力の決まり（要件定義書の 5 章）。前後の空白（全角も）を除いてから確かめる。
 * 文字数は code point で数える（絵文字 1 つは 1 文字）。投稿した人は、ここでは受け取らない。
 */
public record PostRequest(
		// 目に見える文字が 1 つはあること。改行などの制御文字は入れられない
		@NotNull @Pattern(regexp = "(?=.*[^\\p{Z}\\p{C}])[^\\p{Cc}\\p{Cs}]{1,50}") String dishName,
		// 改行とタブは入れられる。改行は、下で LF にそろえてから確かめる
		@NotNull @Pattern(regexp = "(?s)(?=.*[^\\p{Z}\\p{C}])(?:[^\\p{Cc}\\p{Cs}]|\\n|\\t){1,500}") String body) {

	public PostRequest {
		dishName = strip(dishName);
		// ブラウザーは改行を CRLF（2 文字）で送るので、1 文字にそろえる
		body = strip((body == null) ? null : body.replace("\r\n", "\n"));
	}

	private static String strip(String value) {
		return (value == null) ? null : value.strip();
	}

	/** うっかり記録に書いても中身が出ないように、文字にした時は隠す。 */
	@Override
	public String toString() {
		return "PostRequest[(隠した)]";
	}

}
