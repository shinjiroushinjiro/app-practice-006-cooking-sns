package com.example.hinata.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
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
		String request = "POST /api/auth/register HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\n"
				+ sizeHeader + "\r\nConnection: close\r\n\r\n" + body;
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
