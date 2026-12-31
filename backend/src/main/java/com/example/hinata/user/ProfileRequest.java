package com.example.hinata.user;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 直す画面から送られてくる名前と一言と、入力の決まり（要件定義書の 5 章）。前後の空白（全角も）を除いてから確かめる。
 * だれの分かは、ここでは受け取らない。
 */
public record ProfileRequest(
		// 登録（RegisterRequest）と同じ決まり
		@NotNull @Pattern(regexp = "(?=.*[^\\p{Z}\\p{C}])[^\\p{Cc}\\p{Cs}]{1,20}") String name,
		// 空でもよい。改行とタブは入れられる
		@NotNull @Pattern(regexp = "(?:[^\\p{Cc}\\p{Cs}]|\\n|\\t){0,100}") String bio) {

	public ProfileRequest {
		name = (name == null) ? null : name.strip();
		bio = (bio == null) ? null : bio.replace("\r\n", "\n").strip();
	}

	/** うっかり記録に書いても中身が出ないように、文字にした時は隠す。 */
	@Override
	public String toString() {
		return "ProfileRequest[(隠した)]";
	}

}
