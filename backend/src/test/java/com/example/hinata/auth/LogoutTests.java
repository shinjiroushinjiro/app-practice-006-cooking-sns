package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;

/** ログアウトした後は、前の refresh token が使えないこと。 */
class LogoutTests extends AuthApiTestSupport {

	@Test
	void ログアウトした後は前のrefresh_tokenが使えない() throws Exception {
		String token = loginAndGetRefreshToken();

		HttpResponse<String> response = logout(token);

		assertLoggedOut(response);
		assertThat(refresh(token).statusCode()).isEqualTo(401);
	}

	@Test
	void ほかの端末はログインしたまま() throws Exception {
		String mine = loginAndGetRefreshToken();
		String other = loginAndGetRefreshToken();

		assertLoggedOut(logout(mine));

		assertThat(refresh(mine).statusCode()).isEqualTo(401);
		assertThat(refresh(other).statusCode()).isEqualTo(200);
	}

	@Test
	void 二度押しても成功し無効にした時刻は変えない() throws Exception {
		String token = loginAndGetRefreshToken();
		assertLoggedOut(logout(token));
		OffsetDateTime first = revokedAt();

		assertLoggedOut(logout(token));

		assertThat(revokedAt()).isEqualTo(first);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "nisemono", "a.b.c" })
	void 使えないCookieでもCookieは消しほかの記録は変えない(String bad) throws Exception {
		String token = loginAndGetRefreshToken();

		assertLoggedOut(logout(bad));
		assertLoggedOut(logout(null));

		assertThat(refresh(token).statusCode()).isEqualTo(200);
	}

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからのログアウトは断る(String header, String value) throws Exception {
		String token = loginAndGetRefreshToken();

		HttpResponse<String> response = logout(token, header, value);

		assertThat(response.statusCode()).isEqualTo(403);
		assertNoCookie(response);
		assertThat(refresh(token).statusCode()).isEqualTo(200);
	}

	@Test
	void 無効にできなかった時はCookieを消さない() throws Exception {
		String token = loginAndGetRefreshToken();
		HttpResponse<String> response;
		db.sql("alter table refresh_tokens rename to refresh_tokens_away").update();
		try {
			response = logout(token);
		}
		finally {
			db.sql("alter table refresh_tokens_away rename to refresh_tokens").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertNoCookie(response);
	}

	@Test
	void ログに番号を残しtokenは残さない(CapturedOutput output) throws Exception {
		String token = loginAndGetRefreshToken();
		// ファイルには前のテストの行も残るので、ここから後だけを見る
		int linesBefore = logLines().size();

		logout(token);
		logout(token);

		assertThat(output.getAll()).doesNotContain(token);
		assertThat(output.getOut().lines().filter(line -> line.contains("ログアウトした 番号=" + userId(ID))))
			.hasSize(1);
		assertThat(logLines().stream().skip(linesBefore)).anyMatch(line -> line.contains("\"event\":\"logout\""));
	}

	private String loginAndGetRefreshToken() throws Exception {
		HttpResponse<String> response = login(ID, PASSWORD);
		assertThat(response.statusCode()).isEqualTo(200);
		return refreshTokenOf(response);
	}

	private HttpResponse<String> logout(String refreshToken, String... headers) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(uri("/api/auth/logout")).POST(BodyPublishers.noBody());
		if (refreshToken != null) {
			request.header("Cookie", COOKIE_NAME + "=" + refreshToken);
		}
		return send(request, headers);
	}

	/** 204 と、同じ場所の Cookie を空にして期限 0 にする指示。 */
	private void assertLoggedOut(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(204);
		List<String> cookies = response.headers().allValues("Set-Cookie");
		assertThat(cookies).hasSize(1);
		assertThat(cookies.getFirst()).startsWith(COOKIE_NAME + "=;");
		assertThat(cookies.getFirst().toLowerCase(Locale.ROOT))
			.contains("max-age=0", "path=/api/auth", "httponly", "secure", "samesite=strict");
	}

	private OffsetDateTime revokedAt() {
		return db.sql("select revoked_at from refresh_tokens").query(OffsetDateTime.class).single();
	}

}
