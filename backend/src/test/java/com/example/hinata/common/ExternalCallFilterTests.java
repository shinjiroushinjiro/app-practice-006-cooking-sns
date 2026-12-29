package com.example.hinata.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** 本物のサーバーを起動し、呼び出しの文字をそのまま送って確かめる（宛先の名前も自由に変えられるように）。 */
@Import({ TestcontainersConfiguration.class, ExternalCallFilterTests.TestController.class })
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ExternalCallFilterTests {

	private static final AtomicInteger CALLS = new AtomicInteger();

	@Value("${local.server.port}")
	private int port;

	@BeforeEach
	void resetCalls() {
		CALLS.set(0);
	}

	@ParameterizedTest
	@ValueSource(strings = { "127.0.0.1", "localhost", "LOCALHOST", "127.0.0.1:8080" })
	void 許可した宛先は通す(String host) throws IOException {
		assertPassed(send("GET", "/api/test", host));
	}

	@ParameterizedTest
	@ValueSource(strings = { "evil.example", "localhost.evil.example", "evil.example:8080" })
	void 知らない宛先は断る(String host) throws IOException {
		assertRefused(send("GET", "/api/test", host));
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://127.0.0.1:5173", "http://localhost:5173" })
	void このアプリの画面からの書き込みは通す(String origin) throws IOException {
		assertPassed(send("POST", "/api/test", "127.0.0.1", "Origin: " + origin, "Sec-Fetch-Site: same-origin"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://evil.example", "null", "http://127.0.0.1:3000", "https://127.0.0.1:5173",
			"http://127.0.0.1:5173.evil.example" })
	void ほかの画面からの呼び出しは読み書きとも断る(String origin) throws IOException {
		assertRefused(send("POST", "/api/test", "127.0.0.1", "Origin: " + origin));
		assertRefused(send("GET", "/api/test", "127.0.0.1", "Origin: " + origin));
	}

	@ParameterizedTest
	@ValueSource(strings = { "cross-site", "same-site" })
	void 呼び出し元の住所が無くてもほかのサイトからなら断る(String site) throws IOException {
		assertRefused(send("POST", "/api/test", "127.0.0.1", "Sec-Fetch-Site: " + site));
		assertRefused(send("GET", "/api/test", "127.0.0.1", "Sec-Fetch-Site: " + site));
	}

	@Test
	void 住所を直接開いた時は通す() throws IOException {
		assertPassed(send("GET", "/api/test", "127.0.0.1", "Sec-Fetch-Site: none"));
	}

	@Test
	void 書き込みの前の問い合わせにほかのサイトへの許可を返さない() throws IOException {
		String response = send("OPTIONS", "/api/test", "127.0.0.1", "Origin: http://evil.example",
				"Access-Control-Request-Method: POST");

		assertRefused(response);
		assertThat(response).doesNotContainIgnoringCase("Access-Control-Allow-Origin");
	}

	@Test
	void 見つからない時も守りの指示を付ける() throws IOException {
		String response = send("GET", "/api/none", "127.0.0.1");

		assertThat(response).startsWith("HTTP/1.1 404");
		assertSecurityHeaders(response);
	}

	@ParameterizedTest
	@ValueSource(strings = { "application/json", "text/html" })
	void 失敗した時は守りの指示を付け中の情報を出さない(String accept) throws IOException {
		String response = send("GET", "/api/test/fail", "127.0.0.1", "Accept: " + accept);

		assertThat(response).startsWith("HTTP/1.1 500");
		assertSecurityHeaders(response);
		assertThat(response).doesNotContain("secret-detail", "IllegalStateException", "com.example.hinata");
	}

	private void assertPassed(String response) {
		assertThat(response).startsWith("HTTP/1.1 200");
		assertSecurityHeaders(response);
		assertThat(CALLS).hasValue(1);
	}

	private void assertRefused(String response) {
		assertThat(response).startsWith("HTTP/1.1 403");
		assertSecurityHeaders(response);
		// 断った呼び出しは、中の処理まで届かない
		assertThat(CALLS).hasValue(0);
	}

	private void assertSecurityHeaders(String response) {
		assertThat(response).contains("X-Content-Type-Options: nosniff\r\n", "X-Frame-Options: DENY\r\n",
				"Content-Security-Policy: default-src 'none'; frame-ancestors 'none'\r\n",
				"Referrer-Policy: no-referrer\r\n", "Cache-Control: no-store\r\n");
	}

	private String send(String method, String path, String host, String... headers) throws IOException {
		StringBuilder request = new StringBuilder(method + " " + path + " HTTP/1.1\r\n");
		request.append("Host: ").append(host).append("\r\n");
		for (String header : headers) {
			request.append(header).append("\r\n");
		}
		request.append("Content-Length: 0\r\nConnection: close\r\n\r\n");
		try (Socket socket = new Socket("127.0.0.1", port)) {
			socket.setSoTimeout(10_000);
			socket.getOutputStream().write(request.toString().getBytes(StandardCharsets.US_ASCII));
			return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/** テスト用の窓口だけを、ログインなしで開ける（ほかの窓口は、本物と同じで閉じたまま）。 */
	@TestConfiguration(proxyBeanMethods = false)
	static class OpenTestPaths {

		@Bean
		@Order(1)
		SecurityFilterChain openTestPaths(HttpSecurity http) {
			return http.securityMatcher("/api/test/**", "/api/none")
				.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
				.csrf(AbstractHttpConfigurer::disable)
				.build();
		}

	}

	@RestController
	static class TestController {

		@GetMapping("/api/test")
		String read() {
			CALLS.incrementAndGet();
			return "ok";
		}

		@PostMapping("/api/test")
		String write() {
			CALLS.incrementAndGet();
			return "ok";
		}

		@GetMapping("/api/test/fail")
		String fail() {
			throw new IllegalStateException("secret-detail");
		}

	}

}
