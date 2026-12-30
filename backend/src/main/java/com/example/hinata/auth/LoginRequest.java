package com.example.hinata.auth;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** ログインの画面から送られてくる物。DB が扱えない文字や、長すぎる物は、確かめる前に断る。 */
public record LoginRequest(@NotNull @Pattern(regexp = "[A-Za-z0-9]{1,20}") String loginId,
		@NotNull @Size(min = 1, max = 64) String password) {

	public LoginRequest {
		loginId = (loginId == null) ? null : loginId.strip();
	}

	/** うっかり記録に書いても中身が出ないように、文字にした時は隠す。 */
	@Override
	public String toString() {
		return "LoginRequest[(隠した)]";
	}

}
