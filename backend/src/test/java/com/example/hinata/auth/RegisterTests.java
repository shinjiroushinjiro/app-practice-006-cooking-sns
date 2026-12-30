package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.example.hinata.TestcontainersConfiguration;
import com.example.hinata.auth.RegisterService.Registered;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 本物のサーバーと使い捨ての DB で、登録と、もらった札が使えることを確かめる。 */
@Import({ TestcontainersConfiguration.class, RegisterTests.TestController.class })
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class RegisterTests {

	/** 英数字のほかは \\uXXXX の形で送る（文字として正しくない物も、そのまま届けるため）。 */
	private static final JsonMapper JSON = JsonMapper.builder().enable(JsonWriteFeature.ESCAPE_NON_ASCII).build();

	private static final String PASSWORD = "Himitsu-123!";

	private static final String NAME = "はな（架空）";

	private final HttpClient client = HttpClient.newHttpClient();

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private InviteCodeService inviteCodes;

	@Autowired
	private InviteCodeMapper inviteCodeMapper;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private JwtDecoder jwtDecoder;

	@Autowired
	private JdbcClient db;

	/** 普段は本物のまま動く。わざと失敗させるのは、頼んだテストの中だけ（終わると元に戻る）。 */
	@MockitoSpyBean
	private AccessTokenService accessTokens;

	private String code;

	@BeforeEach
	void prepare() {
		db.sql("delete from users").update();
		db.sql("delete from invite_codes").update();
		code = inviteCodes.create().code();
	}

	@Test
	void 登録するともらった札でログインした人の窓口を使える() throws Exception {
		HttpResponse<String> response = register(input());

		assertThat(response.statusCode()).isEqualTo(201);
		String token = tokenOf(response);
		assertThat(callWith(token).statusCode()).isEqualTo(200);
		// サーバーは、札から本人の番号を知る
		assertThat(callWith(token).body()).isEqualTo(userId());
	}

	@Test
	void 札は15分で切れ番号と時刻のほかは入っていない() throws Exception {
		Jwt jwt = jwtDecoder.decode(tokenOf(register(input())));

		assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
		assertThat(jwt.getClaims()).containsOnlyKeys("sub", "iat", "exp");
	}

	@Test
	void 切れた札と書き換えた札とほかの鍵の札は断る() throws Exception {
		String good = tokenOf(register(input()));
		String[] parts = good.split("\\.");
		String otherUser = token(jwtEncoder, "999", Instant.now().plusSeconds(60)).split("\\.")[1];
		JwtEncoder otherKey = new NimbusJwtEncoder(new ImmutableSecret<>(new byte[32]));

		assertThat(callWith(token(jwtEncoder, userId(), Instant.now().plusSeconds(60))).statusCode()).isEqualTo(200);
		assertThat(callWith(token(jwtEncoder, userId(), Instant.now().minusSeconds(2))).statusCode()).isEqualTo(401);
		assertThat(callWith(parts[0] + "." + otherUser + "." + parts[2]).statusCode()).isEqualTo(401);
		assertThat(callWith(token(otherKey, userId(), Instant.now().plusSeconds(60))).statusCode()).isEqualTo(401);
	}

	@Test
	void 小文字の招待コードと前後の空白は通りIDは小文字で保存する() throws Exception {
		Map<String, Object> input = input();
		input.put("inviteCode", "\u3000" + code.toLowerCase() + " ");
		input.put("loginId", " HaNa01 ");
		input.put("name", "\u3000" + NAME + " ");

		assertThat(register(input).statusCode()).isEqualTo(201);

		assertThat(db.sql("select login_id from users").query(String.class).single()).isEqualTo("hana01");
		assertThat(db.sql("select name from users").query(String.class).single()).isEqualTo(NAME);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "WRONG", "ZZZZZZZZ" })
	void 違う招待コードは断り登録しない(String wrong) throws Exception {
		Map<String, Object> input = input();
		input.put("inviteCode", wrong);

		assertRefused(register(input), 400, "invite_code_unusable");
		assertThat(userCount()).isZero();
	}

	@Test
	void 期限切れの招待コードは断り新しいコードなら登録できる() throws Exception {
		db.sql("update invite_codes set expires_at = now()").update();
		assertRefused(register(input()), 400, "invite_code_unusable");
		assertThat(userCount()).isZero();

		code = inviteCodes.create().code();
		assertThat(register(input()).statusCode()).isEqualTo(201);
	}

	@Test
	void 招待コードは期限ちょうどから使えない() {
		String hash = db.sql("select code_hash from invite_codes").query(String.class).single();
		OffsetDateTime expiresAt = db.sql("select expires_at from invite_codes").query(OffsetDateTime.class).single();

		assertThat(inviteCodeMapper.existsUsable(hash, expiresAt.minusNanos(1000))).isTrue();
		assertThat(inviteCodeMapper.existsUsable(hash, expiresAt)).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "hana01", "HANA01" })
	void 同じIDは大文字と小文字が違っても断る(String loginId) throws Exception {
		assertThat(register(input()).statusCode()).isEqualTo(201);
		Map<String, Object> second = input();
		second.put("loginId", loginId);

		assertRefused(register(second), 409, "login_id_taken");
		assertThat(userCount()).isEqualTo(1);
	}

	@Test
	void 招待コードが違う時は使われているIDかどうかを教えない() throws Exception {
		assertThat(register(input()).statusCode()).isEqualTo(201);
		Map<String, Object> used = input();
		used.put("inviteCode", "ZZZZZZZZ");
		Map<String, Object> unused = input();
		unused.put("inviteCode", "ZZZZZZZZ");
		unused.put("loginId", "ken01");

		HttpResponse<String> response = register(used);
		assertRefused(response, 400, "invite_code_unusable");
		assertThat(register(unused).body()).isEqualTo(response.body());
	}

	@Test
	void 同じIDで同時に登録しても1人だけ() throws Exception {
		int people = 8;
		CyclicBarrier start = new CyclicBarrier(people);
		try (ExecutorService threads = Executors.newFixedThreadPool(people)) {
			List<Future<Integer>> results = IntStream.range(0, people).mapToObj(i -> threads.submit(() -> {
				Map<String, Object> input = input();
				input.put("loginId", (i % 2 == 0) ? "hana01" : "HANA01");
				start.await();
				return register(input).statusCode();
			})).toList();
			List<Integer> statuses = new ArrayList<>();
			for (Future<Integer> result : results) {
				statuses.add(result.get());
			}
			assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
			assertThat(statuses).filteredOn(status -> status == 409).hasSize(people - 1);
		}
		assertThat(userCount()).isEqualTo(1);
	}

	@Test
	void 札を作れなかった時は登録も無かったことになり同じIDでやり直せる() throws Exception {
		// 1 回目だけ失敗させ、2 回目からは本物を動かす
		doThrow(new IllegalStateException("わざとの失敗")).doCallRealMethod().when(accessTokens).create(anyLong());

		assertThat(register(input()).statusCode()).isEqualTo(500);
		assertThat(userCount()).isZero();

		assertThat(register(input()).statusCode()).isEqualTo(201);
	}

	@ParameterizedTest
	@MethodSource
	void 決まりの内側は通る(String field, String value) throws Exception {
		Map<String, Object> input = input();
		input.put(field, value);

		assertThat(register(input).statusCode()).isEqualTo(201);
	}

	static Stream<Arguments> 決まりの内側は通る() {
		return Stream.of(Arguments.of("loginId", "abc"), Arguments.of("loginId", "a".repeat(20)),
				Arguments.of("name", "あ"), Arguments.of("name", "あ".repeat(20)),
				// 絵文字も 1 文字と数える
				Arguments.of("name", "\uD83C\uDF73".repeat(20)), Arguments.of("password", "a1!~#$%&"),
				Arguments.of("password", "a".repeat(64)));
	}

	@ParameterizedTest
	@MethodSource
	void 決まりに合わない入力は断り中の情報を返さない(String field, Object value, CapturedOutput output) throws Exception {
		Map<String, Object> input = input();
		input.put(field, value);

		HttpResponse<String> response = register(input);

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(JSON.readTree(response.body()).propertyNames()).containsExactlyInAnyOrder("timestamp", "status",
				"error", "path");
		assertThat(userCount()).isZero();
		assertThat(output.getAll()).doesNotContain(PASSWORD, code);
	}

	static Stream<Arguments> 決まりに合わない入力は断り中の情報を返さない() {
		return Stream.of(Arguments.of("inviteCode", null), Arguments.of("inviteCode", "A".repeat(101)),
				Arguments.of("name", null), Arguments.of("name", ""), Arguments.of("name", " \u3000 "),
				Arguments.of("name", "\u200B"), Arguments.of("name", "あ".repeat(21)), Arguments.of("name", "は\u0000な"),
				Arguments.of("name", "は\nな"), Arguments.of("name", "は\uD83C"),
				// 文字の欄に数字（文字に直さず断る）
				Arguments.of("name", 123), Arguments.of("loginId", null),
				Arguments.of("loginId", "ab"), Arguments.of("loginId", "a".repeat(21)), Arguments.of("loginId", "ha na"),
				Arguments.of("loginId", "はなこ"), Arguments.of("loginId", "hana_01"), Arguments.of("password", null),
				Arguments.of("password", "a".repeat(7)), Arguments.of("password", "a".repeat(65)),
				Arguments.of("password", "pass word1"), Arguments.of("password", "ぱすわーどです１"),
				Arguments.of("password", Map.of("a", "b")));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "null", "[]", "{", "\"a\"" })
	void 形の壊れた本文は断る(String body) throws Exception {
		assertThat(send(body, "application/json").statusCode()).isEqualTo(400);
	}

	@Test
	void 画面が送る形のほかは断る() throws Exception {
		assertThat(send(JSON.writeValueAsString(input()), "text/plain").statusCode()).isEqualTo(415);
		assertThat(send("inviteCode=" + code, "application/x-www-form-urlencoded").statusCode()).isEqualTo(415);
		assertThat(userCount()).isZero();
	}

	@Test
	void 先生の印などを一緒に送っても効かない() throws Exception {
		Map<String, Object> input = input();
		input.put("isTeacher", true);
		input.put("is_teacher", true);

		register(input);

		assertThat(db.sql("select count(*) from users where is_teacher").query(Integer.class).single()).isZero();
	}

	@Test
	void パスワードは元に戻せない形で保存し64文字目の違いも見分ける() throws Exception {
		String password = "a".repeat(63);
		Map<String, Object> input = input();
		input.put("password", password + "b");

		assertThat(register(input).statusCode()).isEqualTo(201);

		assertThat(db.sql("select users::text from users").query(String.class).single()).doesNotContain(password);
		String saved = db.sql("select password_hash from users").query(String.class).single();
		assertThat(passwordEncoder.matches(password + "b", saved)).isTrue();
		assertThat(passwordEncoder.matches(password + "c", saved)).isFalse();
	}

	@Test
	void 登録と断った事を番号だけで残し秘密や名前は残さない(CapturedOutput output) throws Exception {
		Path logFile = Path.of(System.getProperty("logging.file.name"));
		int linesBefore = Files.readAllLines(logFile).size();
		String token = tokenOf(register(input()));
		register(input()); // 同じ ID
		Map<String, Object> wrong = input();
		wrong.put("inviteCode", "WRONGCODE");
		register(wrong);

		List<String> newLines = Files.readAllLines(logFile).stream().skip(linesBefore).toList();
		List<JsonNode> events = newLines.stream().map(JSON::readTree).filter(line -> line.has("event")).toList();
		assertThat(events).extracting(event -> event.get("event").asString())
			.containsExactly("user_registered", "request", "request", "invite_code_refused", "request");
		assertThat(events.getFirst().get("userId").asString()).isEqualTo(userId());
		assertThat(events).filteredOn(event -> event.get("event").asString().equals("request"))
			.extracting(event -> event.get("status").asInt())
			.containsExactly(201, 409, 400);
		String all = output.getAll() + String.join("\n", newLines);
		assertThat(all).doesNotContain(PASSWORD, code, "WRONGCODE", token, token.split("\\.")[2], "hana01", NAME);
	}

	@Test
	void 入力の決まりに合わない時は欄の名前だけを残し中身は残さない(CapturedOutput output) throws Exception {
		Path logFile = Path.of(System.getProperty("logging.file.name"));
		int linesBefore = Files.readAllLines(logFile).size();
		Map<String, Object> oneWrong = input();
		oneWrong.put("password", "himitsu pass");
		Map<String, Object> allWrong = Map.of("inviteCode", "himitsu-code".repeat(10), "name", "himitsu\nname", "loginId",
				"himitsu_id", "password", "himitsu pass");

		assertThat(register(oneWrong).statusCode()).isEqualTo(400);
		assertThat(register(allWrong).statusCode()).isEqualTo(400);

		List<String> newLines = Files.readAllLines(logFile).stream().skip(linesBefore).toList();
		List<JsonNode> events = newLines.stream().map(JSON::readTree).filter(line -> line.has("event")).toList();
		assertThat(events).extracting(event -> event.get("event").asString())
			.containsExactly("input_refused", "request", "input_refused", "request");
		assertThat(events).filteredOn(event -> event.has("fields"))
			.extracting(event -> event.get("fields").asString())
			.containsExactly("password", "inviteCode,loginId,name,password");
		assertThat(output.getOut()).containsOnlyOnce("入力の決まりに合わない 欄=password" + System.lineSeparator());
		assertThat(output.getAll() + String.join("\n", newLines)).doesNotContain("himitsu", code, "hana01", NAME);
	}

	@Test
	void 文字にした時に秘密が出ない() {
		assertThat(new RegisterRequest(code, NAME, "hana01", PASSWORD).toString()).doesNotContain(code, NAME, "hana01",
				PASSWORD);
		assertThat(new Registered(1, "himitsu-no-fuda").toString()).doesNotContain("himitsu");
		assertThat(new RegisterController.RegisterResponse("himitsu-no-fuda").toString()).doesNotContain("himitsu");
	}

	@Test
	void 登録の窓口は書き込みの呼び出しだけを開ける() throws Exception {
		HttpRequest request = HttpRequest.newBuilder(uri("/api/auth/register")).build();

		assertThat(client.send(request, BodyHandlers.ofString()).statusCode()).isEqualTo(401);
	}

	private Map<String, Object> input() {
		return new HashMap<>(Map.of("inviteCode", code, "name", NAME, "loginId", "hana01", "password", PASSWORD));
	}

	private void assertRefused(HttpResponse<String> response, int status, String reason) {
		assertThat(response.statusCode()).isEqualTo(status);
		assertThat(response.body()).isEqualTo("{\"reason\":\"" + reason + "\"}");
	}

	private String tokenOf(HttpResponse<String> response) {
		JsonNode body = JSON.readTree(response.body());
		assertThat(body.propertyNames()).containsExactly("accessToken");
		return body.get("accessToken").asString();
	}

	private String token(JwtEncoder encoder, String subject, Instant expiresAt) {
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(subject)
			.issuedAt(expiresAt.minusSeconds(900))
			.expiresAt(expiresAt)
			.build();
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
			.getTokenValue();
	}

	private String userId() {
		return db.sql("select id::text from users").query(String.class).single();
	}

	private int userCount() {
		return db.sql("select count(*) from users").query(Integer.class).single();
	}

	private HttpResponse<String> register(Map<String, Object> input) throws IOException, InterruptedException {
		return send(JSON.writeValueAsString(input), "application/json");
	}

	private HttpResponse<String> send(String body, String contentType) throws IOException, InterruptedException {
		HttpRequest request = HttpRequest.newBuilder(uri("/api/auth/register"))
			.header("Content-Type", contentType)
			.POST(BodyPublishers.ofString(body))
			.build();
		return client.send(request, BodyHandlers.ofString());
	}

	private HttpResponse<String> callWith(String token) throws IOException, InterruptedException {
		HttpRequest request = HttpRequest.newBuilder(uri("/api/register-test/me"))
			.header("Authorization", "Bearer " + token)
			.build();
		return client.send(request, BodyHandlers.ofString());
	}

	private URI uri(String path) {
		return URI.create("http://127.0.0.1:" + port + path);
	}

	@RestController
	static class TestController {

		@GetMapping("/api/register-test/me")
		String me(Authentication authentication) {
			return authentication.getName();
		}

	}

}
