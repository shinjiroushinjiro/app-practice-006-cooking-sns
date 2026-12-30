package com.example.hinata.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** ログインしていない人が、どの窓口も使えないことを確かめる（テスト用の窓口も開けない）。 */
@Import({ TestcontainersConfiguration.class, SecurityConfigTests.TestController.class })
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SecurityConfigTests {

	private static final String SECRET = "himitsu-no-fuda";

	private static final AtomicInteger CALLS = new AtomicInteger();

	/** 転送の指示が返っても付いて行かない（401 の代わりにログイン画面へ送る形になっていないか見るため）。 */
	private final HttpClient client = HttpClient.newHttpClient();

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private MockMvc mvc;

	@BeforeEach
	void resetCalls() {
		CALLS.set(0);
	}

	@ParameterizedTest
	@CsvSource({ "GET,/api/closed-test", "POST,/api/closed-test", "PUT,/api/closed-test", "DELETE,/api/closed-test",
			"GET,/api/none", "GET,/", "GET,/error", "GET,/login", "POST,/login", "GET,/logout", "POST,/logout", "GET,/api/auth/logout" })
	void ログインしていない人はどの窓口も401で断る(String method, String path) throws Exception {
		assertRefused(send(method, path));
	}

	@ParameterizedTest
	@ValueSource(strings = { "Bearer " + SECRET, "Basic dXNlcjpoaW1pdHN1LW5vLWZ1ZGE=", SECRET })
	void でたらめな札やパスワードを付けても断り記録にも残さない(String authorization, CapturedOutput output) throws Exception {
		assertRefused(send("GET", "/api/closed-test", "Authorization", authorization));

		assertThat(output.getAll()).doesNotContain(SECRET, "dXNlcjpoaW1pdHN1LW5vLWZ1ZGE");
	}

	@Test
	void 断った呼び出しを1行だけ残す(CapturedOutput output) throws Exception {
		send("GET", "/api/closed-test");

		assertThat(output.getOut().lines().filter(line -> line.contains("[") && !line.contains("[-]"))).singleElement()
			.asString()
			.contains("呼び出し 方法=GET 窓口=なし 結果=401");
	}

	@Test
	void ほかのサイトからならログインより先に断る() throws Exception {
		assertThat(send("GET", "/api/closed-test", "Origin", "http://evil.example").statusCode()).isEqualTo(403);
		assertThat(CALLS).hasValue(0);
	}

	@Test
	void ログインした人は読み書きとも通す() throws Exception {
		mvc.perform(get("http://localhost/api/closed-test").with(jwt())).andExpect(status().isOk());
		mvc.perform(post("http://localhost/api/closed-test").with(jwt())).andExpect(status().isOk());

		assertThat(CALLS).hasValue(2);
	}

	private void assertRefused(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(401);
		assertThat(response.body()).isEmpty();
		Map<String, String> expected = Map.of("WWW-Authenticate", "Bearer", "X-Content-Type-Options", "nosniff",
				"X-Frame-Options", "DENY", "Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'",
				"Referrer-Policy", "no-referrer", "Cache-Control", "no-store");
		// ログインの部品も同じ指示を付けるので、二重になっていないことも見る
		expected.forEach((name, value) -> assertThat(response.headers().allValues(name)).as(name).containsExactly(value));
		// サーバーに「ログイン中」の記録を作らない
		assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
		assertThat(CALLS).hasValue(0);
	}

	private HttpResponse<String> send(String method, String path, String... headers)
			throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
			.method(method, BodyPublishers.noBody());
		if (headers.length > 0) {
			request.headers(headers);
		}
		return client.send(request.build(), BodyHandlers.ofString());
	}

	@RestController
	static class TestController {

		@RequestMapping("/api/closed-test")
		String call() {
			CALLS.incrementAndGet();
			return "ok";
		}

	}

}
