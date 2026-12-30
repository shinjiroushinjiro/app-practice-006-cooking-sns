package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;

/** ログインの受け入れ条件 L1〜L5・L8 と、パスワードを当てられない・もらさないための守り。 */
class LoginTests extends AuthApiTestSupport {

	/** 同時に試す人数。5 回の上限より、十分に多くする。 */
	private static final int PEOPLE = 12;

	// ---- L1 ----

	@ParameterizedTest
	@ValueSource(strings = { "hana01", "HANA01", "HaNa01" })
	void L1_正しいIDとパスワードで入れ2つのtokenが出る(String loginId) throws Exception {
		assertThat(register("ken01", "Betsujin-789!").statusCode()).isEqualTo(201);

		HttpResponse<String> response = login(loginId, PASSWORD);

		assertThat(response.statusCode()).isEqualTo(200);
		String refreshToken = refreshTokenOf(response);
		assertUsableAccessToken(accessTokenOf(response), userId(ID));
		assertUsableAccessToken(accessTokenOf(refresh(refreshToken)), userId(ID));
	}

	@Test
	void L1_同時にログインしても全員入れ別々のrefresh_tokenをもらう() throws Exception {
		// 同じ人の JWT を同じ秒に作ると、中身が同じになり、token_hash の重なりで失敗しやすい
		List<HttpResponse<String>> responses = loginTogether(PEOPLE, PASSWORD);

		assertThat(responses).extracting(HttpResponse::statusCode).containsOnly(200);
		Set<String> tokens = new HashSet<>();
		for (HttpResponse<String> response : responses) {
			tokens.add(refreshTokenOf(response));
		}
		assertThat(tokens).hasSize(PEOPLE);
		for (String token : tokens) {
			assertThat(refresh(token).statusCode()).isEqualTo(200);
		}
	}

	// ---- L2・L8 ----

	@ParameterizedTest
	@ValueSource(strings = { WRONG_PASSWORD, "himitsu-123!", "Himitsu-123", "Himitsu-123!!", "Betsujin-789!" })
	void L2_パスワードが違うと断りtokenを出さない(String wrong) throws Exception {
		// 最後の 1 つは、ほかの人の正しいパスワード
		assertThat(register("ken01", "Betsujin-789!").statusCode()).isEqualTo(201);
		int before = refreshTokenCount();

		assertRefused(login(ID, wrong), 401, "login_failed");

		assertThat(refreshTokenCount()).isEqualTo(before);
	}

	@Test
	void L2_IDとパスワードのどちらが違うかを返事から分からなくする() throws Exception {
		HttpResponse<String> wrongPassword = login(ID, WRONG_PASSWORD);
		HttpResponse<String> unknownId = login("dareka99", PASSWORD);

		assertRefused(wrongPassword, 401, "login_failed");
		assertRefused(unknownId, 401, "login_failed");
		assertThat(headersWithoutDate(unknownId)).isEqualTo(headersWithoutDate(wrongPassword));
	}

	@Test
	void L8_存在しないIDは何回試しても同じ返事でlockoutしない() throws Exception {
		failLogin("dareka99", 12);

		// ほかの人のログインにも影響しない
		assertThat(failedCount()).isZero();
		assertThat(login(ID, PASSWORD).statusCode()).isEqualTo(200);
	}

	// ---- L3 ----

	@Test
	void L3_5回目までは401で6回目からは正しいパスワードでも429() throws Exception {
		failLogin(ID, 5);

		assertRefused(login(ID, PASSWORD), 429, "account_locked");
		assertRefused(login(ID, WRONG_PASSWORD), 429, "account_locked");
		assertRefused(login(ID, PASSWORD), 429, "account_locked");
		assertThat(refreshTokenCount()).isZero();
	}

	@Test
	void L3_lockoutは15分で終わる前は断り終われば入れる() throws Exception {
		failLogin(ID, 5);
		double seconds = db.sql("select extract(epoch from locked_until - now()) from users where login_id = ?")
			.param(ID)
			.query(Double.class)
			.single();
		assertThat(seconds).isBetween(900.0 - 30, 900.0 + 30);

		db.sql("update users set locked_until = now() + interval '1 minute' where login_id = ?").param(ID).update();
		assertRefused(login(ID, PASSWORD), 429, "account_locked");

		finishLockout();
		assertThat(login(ID, PASSWORD).statusCode()).isEqualTo(200);
	}

	@Test
	void L3_lockoutの間に試しても終わりの時刻は延びない() throws Exception {
		failLogin(ID, 5);
		OffsetDateTime until = lockedUntil();
		assertThat(until).isNotNull();

		for (int i = 0; i < 6; i++) {
			assertRefused(login(ID, WRONG_PASSWORD), 429, "account_locked");
		}

		assertThat(lockedUntil()).isEqualTo(until);
	}

	@Test
	void L3_大文字と小文字を変えて試しても同じ人の回数として数える() throws Exception {
		for (String loginId : List.of("hana01", "HANA01", "Hana01", "hAna01", "haNa01")) {
			assertRefused(login(loginId, WRONG_PASSWORD), 401, "login_failed");
		}

		assertRefused(login("hanA01", PASSWORD), 429, "account_locked");
	}

	@Test
	void L3_1人のlockoutでほかの人は止まらない() throws Exception {
		assertThat(register("ken01", PASSWORD).statusCode()).isEqualTo(201);
		failLogin(ID, 5);

		assertRefused(login(ID, PASSWORD), 429, "account_locked");
		assertThat(login("ken01", PASSWORD).statusCode()).isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void L3_同時にたくさん間違えても試せるのは5回まで(boolean afterLockout) throws Exception {
		if (afterLockout) {
			// lockout が終わった直後は、回数を 0 に戻す処理も同時に走る
			failLogin(ID, 5);
			finishLockout();
		}

		List<HttpResponse<String>> responses = loginTogether(PEOPLE, WRONG_PASSWORD);

		// 401 は、パスワードを確かめたという意味。5 回より多ければ、上限をすり抜けている
		assertThat(responses).filteredOn(response -> response.statusCode() == 401).hasSize(5);
		assertThat(responses).filteredOn(response -> response.statusCode() == 429).hasSize(PEOPLE - 5);
		assertRefused(login(ID, PASSWORD), 429, "account_locked");
	}

	// ---- L4 ----

	@Test
	void L4_5回目より前に成功すると回数が0に戻る() throws Exception {
		failLogin(ID, 4);
		assertThat(failedCount()).isEqualTo(4);

		assertThat(login(ID, PASSWORD).statusCode()).isEqualTo(200);
		assertThat(failedCount()).isZero();

		// 前の 4 回が残っていれば、ここで lockout になる
		failLogin(ID, 4);
		assertThat(login(ID, PASSWORD).statusCode()).isEqualTo(200);
	}

	@Test
	void L4_lockoutが終わった後の間違いは1回目から数え直す() throws Exception {
		failLogin(ID, 5);
		finishLockout();

		failLogin(ID, 1);
		assertThat(failedCount()).isEqualTo(1);
		failLogin(ID, 3);
		assertThat(login(ID, PASSWORD).statusCode()).isEqualTo(200);
		assertThat(failedCount()).isZero();
	}

	@Test
	void L4_lockoutが終わった後も5回間違えればまたlockoutする() throws Exception {
		failLogin(ID, 5);
		finishLockout();

		failLogin(ID, 5);

		assertRefused(login(ID, PASSWORD), 429, "account_locked");
	}

	// ---- L5 ----

	@Test
	void L5_停止中の人はパスワードが正しい時だけ停止中と伝える() throws Exception {
		suspend(true);

		assertRefused(login(ID, WRONG_PASSWORD), 401, "login_failed");
		assertRefused(login(ID, PASSWORD), 403, "account_suspended");
		assertThat(refreshTokenCount()).isZero();

		suspend(false);
		assertThat(login(ID, PASSWORD).statusCode()).isEqualTo(200);
	}

	@Test
	void L5_停止中の人も5回間違えるとlockoutする() throws Exception {
		suspend(true);
		failLogin(ID, 5);

		// ここで 403 を返すと、パスワードを当て続けられる
		assertRefused(login(ID, PASSWORD), 429, "account_locked");
	}

	// ---- 入力 ----

	@ParameterizedTest
	@MethodSource
	void 欠けた入力や空の入力は400で断り間違いの回数に入れない(String field, Object value) throws Exception {
		Map<String, Object> input = new HashMap<>(Map.of("loginId", ID, "password", PASSWORD));
		input.put(field, value);
		HttpResponse<String> unusable = post("/api/auth/login", input);
		input.remove(field);
		HttpResponse<String> missing = post("/api/auth/login", input);

		assertThat(List.of(unusable, missing)).allSatisfy(response -> {
			assertThat(response.statusCode()).isEqualTo(400);
			// 理由や中の情報（打ったパスワード、例外の名前）は返さない
			assertThat(response.body()).doesNotContain(PASSWORD, "Exception", "errors", "reason");
			assertNoCookie(response);
		});
		assertThat(failedCount()).isZero();
	}

	static Stream<Arguments> 欠けた入力や空の入力は400で断り間違いの回数に入れない() {
		return Stream.of(Arguments.of("loginId", null), Arguments.of("loginId", ""), Arguments.of("password", null),
				Arguments.of("password", ""), Arguments.of("password", Map.of("a", "b")));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "null", "[]", "{" })
	void 形の壊れた本文は400で断る(String body) throws Exception {
		assertThat(postRaw("/api/auth/login", body).statusCode()).isEqualTo(400);
	}

	@Test
	void 長すぎる入力やDBが扱えない文字でもサーバーを失敗させない() throws Exception {
		assertThat(login(ID, "a".repeat(1000)).statusCode()).isIn(400, 401);
		assertThat(login("a".repeat(1000), PASSWORD).statusCode()).isIn(400, 401);
		assertThat(login("hana01\u0000", PASSWORD).statusCode()).isIn(400, 401);
		assertThat(login(ID, PASSWORD + "\u0000").statusCode()).isIn(400, 401);
		// 文字数は上限内でも、byte 数が bcrypt の上限（72）を超える
		assertThat(login(ID, "あ".repeat(64)).statusCode()).isIn(400, 401);
	}

	// ---- 外のサイト ----

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからのログインは中に入れずに断る(String header, String value) throws Exception {
		HttpResponse<String> correct = login(ID, PASSWORD, header, value);
		HttpResponse<String> wrong = login(ID, WRONG_PASSWORD, header, value);

		assertThat(List.of(correct, wrong)).allSatisfy(response -> {
			assertThat(response.statusCode()).isEqualTo(403);
			assertThat(response.body()).isEmpty();
			assertNoCookie(response);
		});
		assertThat(refreshTokenCount()).isZero();
		// 外のサイトから、わざと間違えて lockout させることもできない
		assertThat(failedCount()).isZero();
	}

	@Test
	void このアプリの画面からのログインは通す() throws Exception {
		assertThat(login(ID, PASSWORD, "Origin", "http://127.0.0.1:5173", "Sec-Fetch-Site", "same-origin").statusCode())
			.isEqualTo(200);
	}

	@Test
	void ログインの窓口は書き込みの呼び出しだけを開ける() throws Exception {
		assertThat(send(HttpRequest.newBuilder(uri("/api/auth/login"))).statusCode()).isEqualTo(401);
	}

	// ---- もれないこと ----

	@Test
	void パスワードもtokenもDBにそのまま残らない() throws Exception {
		login(ID, WRONG_PASSWORD);
		HttpResponse<String> response = login(ID, PASSWORD);
		String accessToken = accessTokenOf(response);
		String refreshToken = refreshTokenOf(response);
		String refreshed = accessTokenOf(refresh(refreshToken));

		assertThat(databaseText()).contains(ID)
			.doesNotContain(PASSWORD, WRONG_PASSWORD, accessToken, refreshToken, refreshed)
			.doesNotContain(signatureOf(accessToken), signatureOf(refreshToken), signatureOf(refreshed));
		String hash = db.sql("select token_hash from refresh_tokens").query(String.class).single();
		// 別の書き方に変えただけ（元に戻せる）なら、元より短くならない。一部を切り取っただけの物も断る
		assertThat(hash).isNotBlank().hasSizeLessThanOrEqualTo(128);
		assertThat(refreshToken).hasSizeGreaterThan(128).doesNotContain(hash);
	}

	@Test
	void ログに秘密もIDも名前も残さない(CapturedOutput output) throws Exception {
		int linesBefore = logLines().size();
		HttpResponse<String> success = login(ID, PASSWORD);
		String accessToken = accessTokenOf(success);
		String refreshToken = refreshTokenOf(success);
		String refreshed = accessTokenOf(refresh(refreshToken));
		refresh("nisemono-no-fuda");
		statusWithBearer(refreshToken);
		login("dareka99", WRONG_PASSWORD);
		postRaw("/api/auth/login", "{\"loginId\":\"hana01\",\"password\":\"" + PASSWORD + "\"");
		post("/api/auth/login", Map.of("loginId", "", "password", PASSWORD));
		suspend(true);
		login(ID, PASSWORD);
		failLogin(ID, 5);
		login(ID, PASSWORD);

		List<String> newLines = logLines().stream().skip(linesBefore).toList();
		// ログが取れていないだけで通ることを防ぐ。呼び出し 1 回につき 1 行ある
		List<Integer> statuses = newLines.stream()
			.map(JSON::readTree)
			.filter(line -> line.has("event") && line.get("event").asString().equals("request"))
			.map(line -> line.get("status").asInt())
			.toList();
		assertThat(statuses).containsExactly(200, 200, 401, 401, 401, 400, 400, 403, 401, 401, 401, 401, 401, 429);
		assertNoSecrets(output.getAll(), accessToken, refreshToken, refreshed);
		assertNoSecrets(String.join("\n", newLines), accessToken, refreshToken, refreshed);
	}

	@Test
	void ログインの失敗と一時停止を利用者の番号でログに残す() throws Exception {
		long userId = userId(ID);
		int linesBefore = logLines().size();

		failLogin(ID, 5);
		login("dareka99", WRONG_PASSWORD);

		List<String> events = logLines().stream()
			.skip(linesBefore)
			.map(JSON::readTree)
			.filter(line -> line.has("event") && !line.get("event").asString().equals("request"))
			.map(line -> line.get("event").asString() + ":"
					+ (line.has("userId") ? line.get("userId").asString() : "番号なし"))
			.toList();
		// 存在しない ID の失敗は、番号が無いので番号なしで残す（打った ID は書かない）
		assertThat(events).containsExactly("login_failed:" + userId, "login_failed:" + userId,
				"login_failed:" + userId, "login_failed:" + userId, "login_failed:" + userId,
				"account_locked:" + userId, "login_failed:番号なし");
	}

	@Test
	void DBの失敗でログインできない時もtokenを出さず秘密をもらさない(CapturedOutput output) throws Exception {
		int linesBefore = logLines().size();
		HttpResponse<String> response;
		db.sql("alter table refresh_tokens rename to refresh_tokens_away").update();
		try {
			response = login(ID, PASSWORD);
		}
		finally {
			db.sql("alter table refresh_tokens_away rename to refresh_tokens").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertNoCookie(response);
		assertThat(response.body()).doesNotContain("accessToken", "refresh_tokens", "Exception");
		String newLines = String.join("\n", logLines().stream().skip(linesBefore).toList());
		assertThat(newLines).contains("\"event\":\"failure\"");
		assertNoSecrets(output.getAll());
		assertNoSecrets(newLines);
		assertThat(login(ID, PASSWORD).statusCode()).isEqualTo(200);
	}

	private void assertNoSecrets(String log, String... tokens) {
		assertThat(log).doesNotContain(PASSWORD, WRONG_PASSWORD, "nisemono-no-fuda", ID, "dareka99", NAME);
		for (String token : tokens) {
			assertThat(log).doesNotContain(token, signatureOf(token));
		}
	}

	private String signatureOf(String jwt) {
		return jwt.substring(jwt.lastIndexOf('.') + 1);
	}

	private OffsetDateTime lockedUntil() {
		return db.sql("select locked_until from users where login_id = ?").param(ID).query(OffsetDateTime.class).single();
	}

	private Map<String, List<String>> headersWithoutDate(HttpResponse<String> response) {
		Map<String, List<String>> headers = new HashMap<>(response.headers().map());
		headers.remove("date");
		return headers;
	}

}
