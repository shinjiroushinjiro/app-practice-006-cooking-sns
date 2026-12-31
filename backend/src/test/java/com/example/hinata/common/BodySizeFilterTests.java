package com.example.hinata.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;

/** 本物のサーバーに、だれでも呼べる登録の窓口から大きな本文を送り、読み込む前に断ることを確かめる。 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class BodySizeFilterTests {

	private static final int MAX_BYTES = 16 * 1024;

	/** 入力の形は正しいが、招待コードが違う。中の処理まで届いた時だけ、この理由が返る。 */
	private static final String INPUT = """
			{"inviteCode":"ZZZZZZZZ","name":"はな（架空）","loginId":"hana01","password":"Himitsu-123!"}""";

	private static final String REACHED = "invite_code_unusable";

	@Value("${local.server.port}")
	private int port;

	@Test
	void 上限ちょうどの本文は通す() throws IOException {
		String response = send("Content-Length: " + MAX_BYTES, padded(MAX_BYTES));

		assertThat(response).startsWith("HTTP/1.1 400").contains(REACHED);
	}

	@Test
	void 上限を1バイト超えた本文は断る() throws IOException {
		String response = send("Content-Length: " + (MAX_BYTES + 1), padded(MAX_BYTES + 1));

		assertRefused(response, 413);
	}

	@Test
	void 本文が届くのを待たずに断る() throws IOException {
		// 20MB と名乗るだけで、本文は送らない。読み込もうとすると、返事が来ない
		assertRefused(send("Content-Length: 20000000", ""), 413);
	}

	@Test
	void 大きさを名乗らない本文は断る() throws IOException {
		String chunk = Integer.toHexString(INPUT.getBytes(StandardCharsets.UTF_8).length) + "\r\n" + INPUT + "\r\n0\r\n\r\n";

		assertRefused(send("Transfer-Encoding: chunked", chunk), 411);
	}

	// ---- 写真を送る窓口（POST /api/posts）だけ上限が大きい ----

	/** 本文は送らないので、読み込もうとすると返事が来ない。401 が返れば、大きさの確認は通り、ログインの確認で断られたと分かる。 */
	@Test
	void 投稿の窓口は16KBを超えても大きさでは断らずログインしていない人は読み込む前に断る() throws IOException {
		// 5MB の写真 4 枚と、文字の分
		int fourPhotos = 4 * 5 * 1024 * 1024 + 4 * 1024;

		assertThat(sendHeadOnly("POST /api/posts", fourPhotos)).startsWith("HTTP/1.1 401");
	}

	@Test
	void 投稿の窓口も写真4枚分を大きく超える本文は読み込む前に断る() throws IOException {
		assertRefused(sendHeadOnly("POST /api/posts", 25_000_000), 413);
	}

	@Test
	void 投稿の窓口も大きさを名乗らない本文は断る() throws IOException {
		assertRefused(send("POST /api/posts", "multipart/form-data; boundary=x", "Transfer-Encoding: chunked",
				"5\r\n--x--\r\n0\r\n\r\n"), 411);
	}

	@ParameterizedTest
	@ValueSource(strings = { "POST /api/auth/login", "POST /api/auth/refresh", "PUT /api/posts", "GET /api/posts",
			"POST /api/posts/1", "POST /api/posts/1/comments", "POST /api/postsx", "POST /api/images/1", "PUT /api/me",
			"POST /api/me/icon", "PUT /api/me/iconx", "PUT /api/users/1/icon" })
	void 写真を送らない窓口の上限は16KBのまま(String target) throws IOException {
		assertRefused(sendHeadOnly(target, MAX_BYTES + 1), 413);
	}

	@Test
	void アイコンを替える窓口は写真1枚分まで大きさでは断らず大きく超える本文は読み込む前に断る() throws IOException {
		int onePhoto = 5 * 1024 * 1024 + 4 * 1024;

		assertThat(sendHeadOnly("PUT /api/me/icon", onePhoto)).startsWith("HTTP/1.1 401");
		assertRefused(sendHeadOnly("PUT /api/me/icon", 6_000_000), 413);
	}

	private void assertRefused(String response, int status) {
		assertThat(response).startsWith("HTTP/1.1 " + status).doesNotContain(REACHED);
		// 断った返事にも、守りの指示を付ける
		assertThat(response).contains("X-Content-Type-Options: nosniff\r\n", "Cache-Control: no-store\r\n");
	}

	/** 正しい入力の後ろに空白を足して、ちょうどの大きさにする。 */
	private String padded(int bytes) {
		return INPUT + " ".repeat(bytes - INPUT.getBytes(StandardCharsets.UTF_8).length);
	}

	private String send(String sizeHeader, String body) throws IOException {
		return send("POST /api/auth/register", "application/json", sizeHeader, body);
	}

	/** 大きさを名乗るだけで、本文は送らない。 */
	private String sendHeadOnly(String target, int bytes) throws IOException {
		return send(target, "multipart/form-data; boundary=x", "Content-Length: " + bytes, "");
	}

	private String send(String target, String contentType, String sizeHeader, String body) throws IOException {
		String request = target + " HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: " + contentType + "\r\n" + sizeHeader
				+ "\r\nConnection: close\r\n\r\n" + body;
		try (Socket socket = new Socket("127.0.0.1", port)) {
			socket.setSoTimeout(5_000);
			socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
			return body.isEmpty() ? readHead(socket.getInputStream())
					: new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/** 返事の見出しだけを読む。本文を送らない時は、サーバーが続きを待って接続を閉じないため。 */
	private String readHead(InputStream in) throws IOException {
		StringBuilder head = new StringBuilder();
		while (head.indexOf("\r\n\r\n") < 0) {
			int next = in.read();
			assertThat(next).as("見出しの途中で切れた").isNotNegative();
			head.append((char) next);
		}
		return head.toString();
	}

}
