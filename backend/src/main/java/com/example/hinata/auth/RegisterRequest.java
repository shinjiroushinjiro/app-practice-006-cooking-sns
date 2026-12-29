package com.example.hinata.auth;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 登録の画面から送られてくる物と、入力の決まり（要件定義書の 5 章）。
 * パスワードのほかは、前後の空白（全角も）を除いてから確かめる。
 */
public record RegisterRequest(
		// 違うコードは、形の間違いも含めて「使えません」と断るので、ここでは長すぎる物だけを止める
		@NotNull @Size(max = 100) String inviteCode,
		// 目に見える文字が 1 つはあること。改行などの見えない指示の文字は、DB が扱えない物もあるので断る
		@NotNull @Pattern(regexp = "(?=.*[^\\p{Z}\\p{C}])[^\\p{Cc}\\p{Cs}]{1,20}") String name,
		@NotNull @Pattern(regexp = "[A-Za-z0-9]{3,20}") String loginId,
		// 半角の英数字と記号だけ（空白は入らない）
		@NotNull @Pattern(regexp = "[!-~]{8,64}") String password) {

	public RegisterRequest {
		inviteCode = strip(inviteCode);
		name = strip(name);
		loginId = strip(loginId);
	}

	private static String strip(String value) {
		return (value == null) ? null : value.strip();
	}

	/** うっかり記録に書いても中身が出ないように、文字にした時は隠す。 */
	@Override
	public String toString() {
		return "RegisterRequest[(隠した)]";
	}

}
