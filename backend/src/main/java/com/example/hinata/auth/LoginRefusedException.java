package com.example.hinata.auth;

/** ログインを断る時に投げる。理由は、画面に返す言葉になる。 */
public class LoginRefusedException extends RuntimeException {

	public enum Reason {

		LOGIN_FAILED, ACCOUNT_SUSPENDED, ACCOUNT_LOCKED

	}

	private final Reason reason;

	public LoginRefusedException(Reason reason) {
		super(reason.name());
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}

}
