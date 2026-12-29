package com.example.hinata.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy;
import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 本物のサーバーを起動して呼び出し、画面とファイルに残ったログを読んで確かめる。 */
@Import({ TestcontainersConfiguration.class, RequestLogFilterTests.WrappedService.class,
		RequestLogFilterTests.TestController.class })
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class RequestLogFilterTests {

	/** どこかに残ったら困る文字。いろいろな場所に混ぜて送る。 */
	private static final String SECRET = "himitsu-no-moji";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Value("${local.server.port}")
	private int port;

	private int linesBefore;

	@BeforeEach
	void rememberLogFile() throws IOException {
		linesBefore = Files.readAllLines(logFile()).size();
	}

	@Test
	void 呼び出し1回につき1行だけ残し窓口は型で書く(CapturedOutput output) throws IOException {
		assertThat(send("GET", "/api/log-test/12?q=" + SECRET)).startsWith("HTTP/1.1 200");

		assertThat(requestLines(output)).singleElement()
			.asString()
			.containsPattern("^\\d{2}:\\d{2}:\\d{2} INFO  \\[[0-9a-f]{8}] "
					+ "呼び出し 方法=GET 窓口=/api/log-test/\\{id} 結果=200 時間=\\d+ms$");
		JsonNode entry = onlyEvent("request");
		assertThat(entry.get("method").asString()).isEqualTo("GET");
		assertThat(entry.get("route").asString()).isEqualTo("/api/log-test/{id}");
		assertThat(entry.get("status").asInt()).isEqualTo(200);
		assertThat(entry.get("durationMs").isNumber()).isTrue();
		assertThat(entry.get("requestId").asString()).matches("[0-9a-f]{8}");
		assertThat(entry.has("@timestamp")).isTrue();
		assertNotLogged(output, SECRET, "/api/log-test/12");
	}

	@Test
	void 番号は呼び出しごとに変わる() throws IOException {
		send("GET", "/api/log-test/1");
		send("GET", "/api/log-test/1");

		assertThat(events("request")).hasSize(2)
			.extracting(entry -> entry.get("requestId").asString())
			.doesNotHaveDuplicates();
	}

	@Test
	void 窓口が無い時も残し実際の住所は書かない(CapturedOutput output) throws IOException {
		assertThat(send("GET", "/api/none/" + SECRET)).startsWith("HTTP/1.1 404");

		assertThat(requestLines(output)).singleElement().asString().contains("窓口=なし 結果=404");
		assertThat(onlyEvent("request").get("status").asInt()).isEqualTo(404);
		assertNotLogged(output, SECRET);
	}

	@Test
	void 宛先が違って断った時は理由と呼び出しの両方を残す(CapturedOutput output) throws IOException {
		String response = sendRaw("GET /api/log-test/1 HTTP/1.1\r\nHost: " + SECRET + ".example\r\n");

		assertThat(response).startsWith("HTTP/1.1 403");
		assertRefusal(output, "宛先");
	}

	@ParameterizedTest
	@ValueSource(strings = { "Origin: http://" + SECRET + ".example", "Sec-Fetch-Site: cross-site" })
	void 呼び出し元が違って断った時も理由と呼び出しの両方を残す(String header, CapturedOutput output) throws IOException {
		assertThat(send("GET", "/api/log-test/1", header)).startsWith("HTTP/1.1 403");

		assertRefusal(output, "呼び出し元");
	}

	@Test
	void 失敗した時は種類と場所だけを残す(CapturedOutput output) throws IOException {
		assertThat(send("GET", "/api/log-test/fail")).startsWith("HTTP/1.1 500");

		assertFailure(output, "java.lang.IllegalStateException <- java.lang.IllegalArgumentException");
	}

	@Test
	void Springが返事に変えた失敗も種類と場所を残す(CapturedOutput output) throws IOException {
		assertThat(send("GET", "/api/log-test/fail-status")).startsWith("HTTP/1.1 500");

		assertFailure(output, "org.springframework.web.server.ResponseStatusException");
	}

	@Test
	void 処理に入る前に失敗した時は自動で作られたクラスではなく呼んだ行を残す(CapturedOutput output) throws IOException {
		assertThat(send("GET", "/api/log-test/fail-before")).startsWith("HTTP/1.1 500");

		assertFailure(output, "org.springframework.transaction.IllegalTransactionStateException");
	}

	@Test
	void アプリのコードの外で失敗した時は入口の確認役ではなく本当の場所を残す() throws IOException {
		assertThat(send("GET", "/api/log-test/fail-outside")).startsWith("HTTP/1.1 500");

		assertThat(onlyEvent("failure").get("errorPlace").asString()).startsWith("tools.jackson.");
	}

	@Test
	void 送られてきた秘密を画面にもファイルにも残さない(CapturedOutput output) throws IOException {
		// 見出しとクッキー（形の壊れた物も）
		send("GET", "/api/log-test/1", "Authorization: Bearer " + SECRET, "Cookie: token=" + SECRET,
				"X-Request-Id: " + SECRET);
		send("GET", "/api/log-test/1", "Cookie: token=\"" + SECRET + "; a b=" + SECRET);
		// 本文。形の壊れた JSON と、種類の違う値
		assertThat(post("{\"password\":\"" + SECRET + "\"}")).startsWith("HTTP/1.1 200");
		assertThat(post("{\"password\":" + SECRET)).startsWith("HTTP/1.1 400");
		assertThat(post("\"" + SECRET + "\"")).startsWith("HTTP/1.1 400");
		// サーバーが、アプリより前で断る壊れた住所と、知らない方法
		assertThat(send("GET", "/api/log-test/1?q=" + SECRET + "{")).startsWith("HTTP/1.1 400");
		send("GET", "/api/log-test/1?%zz=" + SECRET);
		send(SECRET.toUpperCase(), "/api/log-test/1");

		assertThat(events("request")).isNotEmpty();
		assertNotLogged(output, SECRET, SECRET.toUpperCase());
	}

	@Test
	void ファイルは30日で消す設定になっている() {
		SizeAndTimeBasedRollingPolicy<?> policy = (SizeAndTimeBasedRollingPolicy<?>) fileAppender().getRollingPolicy();

		assertThat(policy.getMaxHistory()).isEqualTo(30);
		assertThat(policy.isCleanHistoryOnStart()).isTrue();
	}

	private void assertRefusal(CapturedOutput output, String reason) throws IOException {
		assertThat(output.getOut()).containsOnlyOnce("外のサイトからの呼び出しを断った 理由=" + reason + System.lineSeparator());
		assertThat(requestLines(output)).singleElement().asString().contains("窓口=なし 結果=403");
		JsonNode refusal = onlyEvent("external_call_refused");
		assertThat(refusal.get("reason").asString()).isEqualTo(reason);
		assertSameRequest(refusal);
		assertNotLogged(output, SECRET);
	}

	private void assertFailure(CapturedOutput output, String type) throws IOException {
		assertThat(output.getOut()).containsOnlyOnce("失敗 種類=" + type + " 場所=");
		assertThat(requestLines(output)).singleElement().asString().contains("結果=500");
		JsonNode failure = onlyEvent("failure");
		assertThat(failure.get("errorType").asString()).isEqualTo(type);
		assertThat(failure.get("errorPlace").asString())
			.matches("com\\.example\\.hinata\\.common\\.RequestLogFilterTests\\$TestController\\.fail\\w*:\\d+");
		assertSameRequest(failure);
		assertNotLogged(output, SECRET);
	}

	/** 出来事の行と、呼び出しの行が、同じ番号でつながる。 */
	private void assertSameRequest(JsonNode event) throws IOException {
		assertThat(event.get("requestId")).isEqualTo(onlyEvent("request").get("requestId"));
	}

	private void assertNotLogged(CapturedOutput output, String... words) throws IOException {
		assertThat(output.getAll()).doesNotContain(words);
		assertThat(String.join("\n", newFileLines())).doesNotContain(words);
	}

	private List<String> requestLines(CapturedOutput output) {
		return output.getOut().lines().filter(line -> line.contains("呼び出し 方法=")).toList();
	}

	private JsonNode onlyEvent(String event) throws IOException {
		List<JsonNode> found = events(event);
		assertThat(found).hasSize(1);
		return found.getFirst();
	}

	/** ファイルの新しい行を、全部 JSON として読む（読めない行があれば失敗する）。 */
	private List<JsonNode> events(String event) throws IOException {
		return newFileLines().stream()
			.map(JSON::readTree)
			.filter(entry -> entry.has("event") && entry.get("event").asString().equals(event))
			.toList();
	}

	private List<String> newFileLines() throws IOException {
		return Files.readAllLines(logFile()).stream().skip(linesBefore).toList();
	}

	private Path logFile() {
		return Path.of(fileAppender().getFile());
	}

	/** ログの書き先は、テスト全体で 1 つ。設定の値ではなく、実際に使われている物を見る。 */
	private RollingFileAppender<?> fileAppender() {
		LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
		return (RollingFileAppender<?>) context.getLogger(Logger.ROOT_LOGGER_NAME).getAppender("FILE");
	}

	private String post(String body) throws IOException {
		return sendRaw("POST /api/log-test HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n", body);
	}

	private String send(String method, String target, String... headers) throws IOException {
		StringBuilder head = new StringBuilder(method + " " + target + " HTTP/1.1\r\nHost: 127.0.0.1\r\n");
		for (String header : headers) {
			head.append(header).append("\r\n");
		}
		return sendRaw(head.toString());
	}

	private String sendRaw(String head) throws IOException {
		return sendRaw(head, "");
	}

	private String sendRaw(String head, String body) throws IOException {
		String request = head + "Content-Length: " + body.length() + "\r\nConnection: close\r\n\r\n" + body;
		try (Socket socket = new Socket("127.0.0.1", port)) {
			socket.setSoTimeout(10_000);
			socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
			return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/** テスト用の窓口だけを、ログインなしで開ける（ほかの窓口は、本物と同じで閉じたまま）。 */
	@TestConfiguration(proxyBeanMethods = false)
	static class OpenTestPaths {

		@Bean
		@Order(1)
		SecurityFilterChain openTestPaths(HttpSecurity http) {
			return http.securityMatcher("/api/log-test/**", "/api/none/**")
				.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
				.csrf(AbstractHttpConfigurer::disable)
				.build();
		}

	}

	/** 登録の処理と同じように、Spring が自動でクラスを作って包む。呼ぶと、中に入る前に必ず失敗する。 */
	static class WrappedService {

		@Transactional(propagation = Propagation.MANDATORY)
		public String run() {
			return "ok";
		}

	}

	@RestController
	static class TestController {

		private final WrappedService wrapped;

		TestController(WrappedService wrapped) {
			this.wrapped = wrapped;
		}

		@GetMapping("/api/log-test/fail-before")
		String failBefore() {
			return wrapped.run();
		}

		@GetMapping("/api/log-test/{id}")
		String read(@PathVariable String id) {
			return "ok";
		}

		@PostMapping("/api/log-test")
		String write(@RequestBody Map<String, String> body) {
			return "ok";
		}

		@GetMapping("/api/log-test/fail")
		String fail() {
			throw new IllegalStateException(SECRET, new IllegalArgumentException(SECRET));
		}

		@GetMapping("/api/log-test/fail-status")
		String failStatus() {
			throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, SECRET);
		}

		/** 自分自身が入った一覧。この処理が終わった後、部品が JSON に直す時に失敗する。 */
		@GetMapping("/api/log-test/fail-outside")
		List<Object> failOutside() {
			List<Object> loop = new ArrayList<>();
			loop.add(loop);
			return loop;
		}

	}

}
