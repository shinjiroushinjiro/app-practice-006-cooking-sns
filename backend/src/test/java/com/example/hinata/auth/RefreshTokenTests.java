package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** refresh token の受け入れ条件 L6・L7 と、使えないはずの token を断ること。登録でもらう物も確かめる。 */
class RefreshTokenTests extends AuthApiTestSupport {

	// ---- L6・L7 ----

	@Test
	void L6_翌日でもaccess_tokenを何度でも再発行できる() throws Exception {
		String token = loginAndGetRefreshToken();
		// 1 日たって、残りが 29 日になった形
		setExpiry("29 days");

		for (int i = 0; i < 3; i++) {
			HttpResponse<String> response = refresh(token);
			assertThat(response.statusCode()).isEqualTo(200);
			assertUsableAccessToken(accessTokenOf(response), userId(ID));
		}
	}

	@Test
	void L7_期限はログインから30日() throws Exception {
		String token = loginAndGetRefreshToken();

		assertExpiresInThirtyDays(token);
	}

	@Test
	void L7_期限の前は使え過ぎたら断る() throws Exception {
		String token = loginAndGetRefreshToken();

		setExpiry("1 minute");
		assertThat(refresh(token).statusCode()).isEqualTo(200);

		setExpiry("-1 minute");
		assertRefreshRefused(refresh(token));
	}

	@Test
	void L7_refreshを使っても期限は延びない() throws Exception {
		String token = loginAndGetRefreshToken();
		setExpiry("3 days");
		OffsetDateTime before = expiresAt();

		HttpResponse<String> response = refresh(token);

		assertThat(response.statusCode()).isEqualTo(200);
		// 新しい Cookie を渡すと、ブラウザーの中の 30 日が数え直しになる
		assertNoCookie(response);
		// 記録は 1 つのまま（期限の長い別の記録も増えていない）
		assertThat(expiresAt()).isEqualTo(before);
	}

	// ---- 登録 ----

	@Test
	void 登録した人もログインと同じrefresh_tokenをもらい再発行できる() throws Exception {
		HttpResponse<String> response = register("ken01", PASSWORD);

		assertThat(response.statusCode()).isEqualTo(201);
		assertUsableAccessToken(accessTokenOf(response), userId("ken01"));
		String token = refreshTokenOf(response);
		assertExpiresInThirtyDays(token);
		assertThat(statusWithBearer(token)).isEqualTo(401);
		assertUsableAccessToken(accessTokenOf(refresh(token)), userId("ken01"));
	}

	@Test
	void 登録を断った時はrefresh_tokenを渡さない() throws Exception {
		HttpResponse<String> response = register(ID, PASSWORD);

		assertThat(response.statusCode()).isEqualTo(409);
		assertNoCookie(response);
		assertThat(refreshTokenCount()).isZero();
	}

	@Test
	void refresh_tokenを保存できなかった時は登録も無かったことになる() throws Exception {
		HttpResponse<String> response;
		db.sql("alter table refresh_tokens rename to refresh_tokens_away").update();
		try {
			response = register("ken01", PASSWORD);
		}
		finally {
			db.sql("alter table refresh_tokens_away rename to refresh_tokens").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertNoCookie(response);
		assertThat(db.sql("select count(*) from users where login_id = 'ken01'").query(Integer.class).single()).isZero();
		assertThat(register("ken01", PASSWORD).statusCode()).isEqualTo(201);
	}

	// ---- 2 つの token の取り違え ----

	@Test
	void refresh_tokenはaccess_tokenの代わりに使えない() throws Exception {
		HttpResponse<String> login = login(ID, PASSWORD);

		// 正しい access token なら通る窓口で比べる
		assertThat(statusWithBearer(accessTokenOf(login))).isNotEqualTo(401);
		assertThat(statusWithBearer(refreshTokenOf(login))).isEqualTo(401);
	}

	@Test
	void access_tokenはrefresh_tokenの代わりに使えない() throws Exception {
		HttpResponse<String> login = login(ID, PASSWORD);
		String accessToken = accessTokenOf(login);

		assertThat(refresh(refreshTokenOf(login)).statusCode()).isEqualTo(200);
		assertRefreshRefused(refresh(accessToken));
		// Cookie が無ければ、access token を付けても再発行しない
		assertRefreshRefused(refresh(null, "Authorization", "Bearer " + accessToken));
	}

	// ---- 使えない token ----

	@Test
	void Cookieが無い時や別の名前の時は断る() throws Exception {
		String token = loginAndGetRefreshToken();
		HttpRequest.Builder inBody = HttpRequest.newBuilder(uri("/api/auth/refresh"))
			.header("Content-Type", "application/json")
			.POST(BodyPublishers.ofString("{\"" + COOKIE_NAME + "\":\"" + token + "\"}"));

		assertRefreshRefused(refresh(null));
		assertRefreshRefused(refresh(null, "Cookie", "other=" + token));
		assertRefreshRefused(send(inBody));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "nisemono", "a.b.c", "..." })
	void でたらめな文字は断る(String token) throws Exception {
		assertRefreshRefused(refresh(token));
	}

	@Test
	void 書き換えたrefresh_tokenは断る() throws Exception {
		String token = loginAndGetRefreshToken();
		String[] parts = token.split("\\.");
		assertThat(register("ken01", PASSWORD).statusCode()).isEqualTo(201);
		String otherPayload = refreshTokenOf(login("ken01", PASSWORD)).split("\\.")[1];
		String otherSignature = ((parts[2].charAt(0) == 'A') ? 'B' : 'A') + parts[2].substring(1);

		assertRefreshRefused(refresh(parts[0] + "." + otherPayload + "." + parts[2]));
		assertRefreshRefused(refresh(parts[0] + "." + parts[1] + "." + otherSignature));
		assertRefreshRefused(refresh(parts[0] + "." + parts[1] + "."));
		assertThat(refresh(token).statusCode()).isEqualTo(200);
	}

	@Test
	void 署名が正しくてもDBに記録の無いrefresh_tokenは断る() throws Exception {
		String token = loginAndGetRefreshToken();
		db.sql("delete from refresh_tokens").update();

		assertRefreshRefused(refresh(token));
	}

	@Test
	void 無効にしたrefresh_tokenだけを断りほかの端末は使える() throws Exception {
		String lost = loginAndGetRefreshToken();
		long lostId = db.sql("select id from refresh_tokens").query(Long.class).single();
		String other = loginAndGetRefreshToken();
		// 後からログインしても、前の端末は使えるまま
		assertThat(refresh(lost).statusCode()).isEqualTo(200);

		db.sql("update refresh_tokens set revoked_at = now() - interval '1 minute' where id = ?").param(lostId).update();

		assertRefreshRefused(refresh(lost));
		assertThat(refresh(other).statusCode()).isEqualTo(200);
	}

	@Test
	void 停止中の人には再発行しない() throws Exception {
		String token = loginAndGetRefreshToken();
		assertThat(refresh(token).statusCode()).isEqualTo(200);

		suspend(true);

		assertRefreshRefused(refresh(token));
	}

	@Test
	void lockoutの間もログイン済みの端末は使える() throws Exception {
		// 他人がわざと間違えても、もう入っている人は追い出されない
		String token = loginAndGetRefreshToken();
		failLogin(ID, 5);
		assertRefused(login(ID, PASSWORD), 429, "account_locked");

		assertThat(refresh(token).statusCode()).isEqualTo(200);
	}

	// ---- 外のサイト ----

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからのrefreshは断る(String header, String value) throws Exception {
		String token = loginAndGetRefreshToken();

		HttpResponse<String> response = refresh(token, header, value);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(response.body()).isEmpty();
		assertNoCookie(response);
	}

	@Test
	void このアプリの画面からのrefreshは通し書き込みの呼び出しだけを開ける() throws Exception {
		String token = loginAndGetRefreshToken();
		HttpRequest.Builder read = HttpRequest.newBuilder(uri("/api/auth/refresh"));

		assertThat(refresh(token, "Origin", "http://127.0.0.1:5173", "Sec-Fetch-Site", "same-origin").statusCode())
			.isEqualTo(200);
		assertThat(send(read, "Cookie", COOKIE_NAME + "=" + token).statusCode()).isEqualTo(401);
	}

	private String loginAndGetRefreshToken() throws Exception {
		HttpResponse<String> response = login(ID, PASSWORD);
		assertThat(response.statusCode()).isEqualTo(200);
		return refreshTokenOf(response);
	}

	private void assertRefreshRefused(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(401);
		assertThat(response.body()).doesNotContain("accessToken");
	}

	/** DB の記録と、JWT の中の期限（標準の exp）の両方が 30 日。片方が短いと、翌日に使えなくなる。 */
	private void assertExpiresInThirtyDays(String token) {
		double inDb = db.sql("select extract(epoch from expires_at - now()) from refresh_tokens")
			.query(Double.class)
			.single();
		double inToken = claimsOf(token).get("exp").asLong() - Instant.now().getEpochSecond();

		assertThat(inDb).isBetween(THIRTY_DAYS_SECONDS - 60.0, THIRTY_DAYS_SECONDS + 60.0);
		assertThat(inToken).isBetween(THIRTY_DAYS_SECONDS - 60.0, THIRTY_DAYS_SECONDS + 60.0);
	}

	/** 待つ代わりに、期限を「今から interval 後」に変える。 */
	private void setExpiry(String interval) {
		assertThat(db.sql("update refresh_tokens set expires_at = now() + cast(? as interval)").param(interval).update())
			.isOne();
	}

	private OffsetDateTime expiresAt() {
		return db.sql("select expires_at from refresh_tokens").query(OffsetDateTime.class).single();
	}

}
