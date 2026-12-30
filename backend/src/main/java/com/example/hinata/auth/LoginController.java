package com.example.hinata.auth;

import java.util.Locale;

import com.example.hinata.auth.LoginService.LoggedIn;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** ログイン・refresh・ログアウトの窓口。ログインしていない人も呼べる（SecurityConfig で開けている）。 */
@RestController
public class LoginController {

	private final LoginService login;

	private final RefreshTokenService refreshTokens;

	private final AccessTokenService accessTokens;

	public LoginController(LoginService login, RefreshTokenService refreshTokens, AccessTokenService accessTokens) {
		this.login = login;
		this.refreshTokens = refreshTokens;
		this.accessTokens = accessTokens;
	}

	@PostMapping("/api/auth/login")
	ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
		LoggedIn loggedIn = login.login(request);
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, RefreshTokenService.cookie(loggedIn.refreshToken()).toString())
			.body(new TokenResponse(loggedIn.accessToken()));
	}

	/** access token だけを出し直す。Cookie は出し直さないので、ログインから 30 日で切れる。 */
	@PostMapping("/api/auth/refresh")
	ResponseEntity<TokenResponse> refresh(
			@CookieValue(name = RefreshTokenService.COOKIE_NAME, required = false) String refreshToken) {
		Long userId = refreshTokens.userIdOf(refreshToken);
		if (userId == null) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		return ResponseEntity.ok(new TokenResponse(accessTokens.create(userId)));
	}

	/**
	 * この端末の refresh token を無効にして、Cookie を消す。Cookie が無くても成功にする（二度押しのため）。
	 * 無効にできなかった時は 500 になり、Cookie は残る。
	 */
	@PostMapping("/api/auth/logout")
	ResponseEntity<Void> logout(
			@CookieValue(name = RefreshTokenService.COOKIE_NAME, required = false) String refreshToken) {
		refreshTokens.revoke(refreshToken);
		return ResponseEntity.noContent()
			.header(HttpHeaders.SET_COOKIE, RefreshTokenService.expiredCookie().toString())
			.build();
	}

	@ExceptionHandler
	ResponseEntity<RefusedResponse> refused(LoginRefusedException ex) {
		HttpStatus status = switch (ex.reason()) {
			case LOGIN_FAILED -> HttpStatus.UNAUTHORIZED;
			case ACCOUNT_SUSPENDED -> HttpStatus.FORBIDDEN;
			case ACCOUNT_LOCKED -> HttpStatus.TOO_MANY_REQUESTS;
		};
		return ResponseEntity.status(status).body(new RefusedResponse(ex.reason().name().toLowerCase(Locale.ROOT)));
	}

	record TokenResponse(String accessToken) {

		@Override
		public String toString() {
			return "TokenResponse[accessToken=(隠した)]";
		}

	}

	record RefusedResponse(String reason) {
	}

}
