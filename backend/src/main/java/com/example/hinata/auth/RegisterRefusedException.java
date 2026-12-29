package com.example.hinata.auth;

/** 入力の形は正しいが、登録を断る時の知らせ。 */
public class RegisterRefusedException extends RuntimeException {

	private final Reason reason;

	public RegisterRefusedException(Reason reason) {
		super(reason.name());
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}

	public enum Reason {

		/** 招待コードが違う、または期限切れ。どちらかは教えない。 */
		INVITE_CODE_UNUSABLE,

		/** ログイン ID を、ほかの人が使っている。 */
		LOGIN_ID_TAKEN

	}

}
