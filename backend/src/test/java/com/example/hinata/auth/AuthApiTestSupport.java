package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * ログインと refresh のテストで一緒に使う道具。本物のサーバーを HTTP で呼び、使い捨ての DB を SQL で見る。
 * 本体のクラスは使わない（作り方が変わっても、守りの約束だけを確かめるため）。
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
abstract class AuthApiTestSupport {

	static final JsonMapper JSON = JsonMapper.builder().build();

	static final String ID = "hana01";

	static final String PASSWORD = "Himitsu-123!";

	static final String WRONG_PASSWORD = "Machigai-456!";

	static final String NAME = "はな（架空）";

	static final String COOKIE_NAME = "refresh_token";

	static final long THIRTY_DAYS_SECONDS = 2_592_000;

	private static final String INVITE_CODE = "TESTCDE2";

	private final HttpClient client = HttpClient.newHttpClient();

	@Value("${local.server.port}")
	private int port;

	@Autowired
	JdbcClient db;

	/** hana01 が登録済みで、refresh token の記録は 1 つも無い所から始める。 */
	@BeforeEach
	void prepare() throws Exception {
		db.sql("delete from refresh_tokens").update();
		db.sql("delete from users").update();
		db.sql("delete from invite_codes").update();
		db.sql("""
				insert into invite_codes (code_hash, created_at, expires_at)
				values (encode(sha256(convert_to(?, 'UTF8')), 'hex'), now(), now() + interval '1 hour')
				""").param(INVITE_CODE).update();
		assertThat(register(ID, PASSWORD).statusCode()).isEqualTo(201);
		db.sql("delete from refresh_tokens").update();
	}

	// ---- API を呼ぶ ----

	HttpResponse<String> register(String loginId, String password) throws IOException, InterruptedException {
		return post("/api/auth/register",
				Map.of("inviteCode", INVITE_CODE, "name", NAME, "loginId", loginId, "password", password));
	}

	HttpResponse<String> login(String loginId, String password, String... headers)
			throws IOException, InterruptedException {
		return post("/api/auth/login", Map.of("loginId", loginId, "password", password), headers);
	}

	/** 間違ったパスワードで続けて試す。どの回も 401 で断られることも確かめる。 */
	void failLogin(String loginId, int times) throws IOException, InterruptedException {
		for (int i = 1; i <= times; i++) {
			assertRefused(login(loginId, WRONG_PASSWORD), 401, "login_failed");
		}
	}

	HttpResponse<String> refresh(String refreshToken, String... headers) throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(uri("/api/auth/refresh")).POST(BodyPublishers.noBody());
		if (refreshToken != null) {
			request.header("Cookie", COOKIE_NAME + "=" + refreshToken);
		}
		return send(request, headers);
	}

	/** ログインした人だけの窓口を呼ぶ。窓口がまだ無くても、access token が正しければ 401 にはならない。 */
	int statusWithBearer(String token) throws IOException, InterruptedException {
		return send(HttpRequest.newBuilder(uri("/api/me")), "Authorization", "Bearer " + token).statusCode();
	}

	HttpResponse<String> post(String path, Map<String, ?> body, String... headers)
			throws IOException, InterruptedException {
		return postRaw(path, JSON.writeValueAsString(body), headers);
	}

	HttpResponse<String> postRaw(String path, String body, String... headers) throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(uri(path))
			.header("Content-Type", "application/json")
			.POST(BodyPublishers.ofString(body));
		return send(request, headers);
	}

	HttpResponse<String> send(HttpRequest.Builder request, String... headers) throws IOException, InterruptedException {
		if (headers.length > 0) {
			request.headers(headers);
		}
		return client.send(request.build(), BodyHandlers.ofString());
	}

	/** 返事の本文を、文字に直さず、そのままの形で受け取る（画像用）。 */
	HttpResponse<byte[]> sendForBytes(HttpRequest.Builder request, String... headers)
			throws IOException, InterruptedException {
		if (headers.length > 0) {
			request.headers(headers);
		}
		return client.send(request.build(), BodyHandlers.ofByteArray());
	}

	URI uri(String path) {
		return URI.create("http://127.0.0.1:" + port + path);
	}

	/** 全員がそろってから、一斉に hana01 でログインを試す。 */
	List<HttpResponse<String>> loginTogether(int people, String password) throws Exception {
		CyclicBarrier start = new CyclicBarrier(people);
		try (ExecutorService threads = Executors.newFixedThreadPool(people)) {
			List<Future<HttpResponse<String>>> results = IntStream.range(0, people)
				.mapToObj(i -> threads.submit(() -> {
					start.await();
					return login(ID, password);
				}))
				.toList();
			List<HttpResponse<String>> responses = new ArrayList<>();
			for (Future<HttpResponse<String>> result : results) {
				responses.add(result.get());
			}
			return responses;
		}
	}

	// ---- 返事を読む ----

	/** 断る返事は、理由だけ。Cookie も渡さない。 */
	void assertRefused(HttpResponse<String> response, int status, String reason) {
		assertThat(response.statusCode()).isEqualTo(status);
		assertThat(response.body()).isEqualTo("{\"reason\":\"" + reason + "\"}");
		assertNoCookie(response);
	}

	void assertNoCookie(HttpResponse<String> response) {
		assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
	}

	/** 本文に入れてよいのは access token だけ（refresh token は、画面のコードから読めない Cookie にだけ入れる）。 */
	String accessTokenOf(HttpResponse<String> response) {
		JsonNode body = JSON.readTree(response.body());
		assertThat(body.propertyNames()).containsExactly("accessToken");
		return body.get("accessToken").asString();
	}

	/** その人の、15 分使える access token で、ログインした人の窓口を通れること。 */
	void assertUsableAccessToken(String token, long userId) throws IOException, InterruptedException {
		JsonNode claims = claimsOf(token);
		assertThat(claims.get("sub").asString()).isEqualTo(Long.toString(userId));
		assertThat(claims.get("exp").asLong() - claims.get("iat").asLong()).isEqualTo(900);
		// 窓口がまだ無い間は 404、できた後は 200
		assertThat(statusWithBearer(token)).isIn(200, 404);
	}

	JsonNode claimsOf(String jwt) {
		String[] parts = jwt.split("\\.");
		assertThat(parts).as("JWT は 3 つの部分でできている").hasSize(3);
		return JSON.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
	}

	/** Cookie の属性を全部確かめてから、中の refresh token を返す。 */
	String refreshTokenOf(HttpResponse<String> response) {
		List<String> cookies = response.headers().allValues("Set-Cookie");
		assertThat(cookies).hasSize(1);
		String[] parts = cookies.getFirst().split(";\\s*");
		Map<String, String> attributes = new HashMap<>();
		for (int i = 1; i < parts.length; i++) {
			String[] pair = parts[i].split("=", 2);
			attributes.put(pair[0].toLowerCase(Locale.ROOT), (pair.length == 2) ? pair[1] : "");
		}
		assertThat(attributes).containsEntry("httponly", "")
			.containsEntry("secure", "")
			.containsEntry("samesite", "Strict")
			.containsEntry("path", "/api/auth")
			.containsEntry("max-age", Long.toString(THIRTY_DAYS_SECONDS))
			// 付けると、下の階層の名前のサーバーにも送られる
			.doesNotContainKey("domain");
		assertThat(parts[0]).startsWith(COOKIE_NAME + "=");
		String token = parts[0].substring(COOKIE_NAME.length() + 1);
		assertThat(token).isNotBlank();
		return token;
	}

	// ---- DB を見る・変える ----

	long userId(String loginId) {
		return db.sql("select id from users where login_id = ?").param(loginId).query(Long.class).single();
	}

	int failedCount() {
		return db.sql("select failed_count from users where login_id = ?").param(ID).query(Integer.class).single();
	}

	void suspend(boolean suspended) {
		assertThat(db.sql("update users set is_suspended = ? where login_id = ?").params(suspended, ID).update()).isOne();
	}

	/** 待つ代わりに、lockout の終わりを 1 分前にする。lockout になっていなければ失敗させる。 */
	void finishLockout() {
		assertThat(db.sql("""
				update users set locked_until = now() - interval '1 minute'
				where login_id = ? and locked_until > now()
				""").param(ID).update()).isOne();
	}

	int refreshTokenCount() {
		return db.sql("select count(*) from refresh_tokens").query(Integer.class).single();
	}

	/** 全部の表の中身を、1 つの文字にする。後から足した表も入る。 */
	String databaseText() {
		List<String> tables = db.sql("select table_name from information_schema.tables where table_schema = 'public'")
			.query(String.class)
			.list();
		assertThat(tables).contains("users", "refresh_tokens");
		return tables.stream()
			.map(table -> db.sql("select coalesce(string_agg(t::text, ' '), '') from \"" + table + "\" t")
				.query(String.class)
				.single())
			.collect(Collectors.joining("\n"));
	}

	// ---- ログを見る ----

	List<String> logLines() throws IOException {
		return Files.readAllLines(Path.of(System.getProperty("logging.file.name")));
	}

}
