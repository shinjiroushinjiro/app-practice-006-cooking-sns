package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** アイコン画像を見る窓口と、ログインの確認。受け入れ条件 I1・I6・I8 の、API の分。上書きと漏れは EditIconTests。 */
class IconTests extends PostApiTestSupport {

	private static final String MY_ICON = ME + "/icon";

	private static final byte[] ICON = TestImages.jpeg(Color.BLUE, 30, 30);

	// ---- 見る ----

	@Test
	void I1_選んだ人のアイコンは本人もほかの人も見られ別の人の分とは混ざらない() throws Exception {
		byte[] other = TestImages.jpeg(Color.GREEN, 20, 20);
		putIcon(ID, "hana.jpg", ICON);
		putIcon(OTHER_ID, "ken.jpg", other);

		for (String token : new String[] { hana, ken }) {
			assertIcon(getIcon(userId(ID), token), ICON);
			assertIcon(getIcon(userId(OTHER_ID), token), other);
		}
	}

	@Test
	void I8_選んでいない人とファイルが無い時は中身なしの204でいない人は404() throws Exception {
		assertNoIcon(getIcon(userId(ID), ken));

		db.sql("update users set icon_path = 'kieta.jpg' where login_id = ?").param(ID).update();
		assertNoIcon(getIcon(userId(ID), ken));

		for (long missing : new long[] { Long.MAX_VALUE, 0, -1 }) {
			assertThat(getIcon(missing, hana).statusCode()).as("番号 %d", missing).isEqualTo(404);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1.5", "9223372036854775808" })
	void 番号が数字でない時や桁あふれの時は断る(String id) throws Exception {
		assertThat(get("/api/users/" + id + "/icon", bearer(hana)).statusCode()).isEqualTo(400);
	}

	// ---- I6 ログインしていない人と、外のサイト ----

	@Test
	void I6_ログインしていない人や使えないtokenでは見られず替えられない() throws Exception {
		putIcon(ID, "hana.jpg", ICON);
		// ログインした人なら、見ることも替えることもできる
		assertIcon(getIcon(userId(ID), hana), ICON);
		assertThat(changeIcon(bearer(ken)).statusCode()).isEqualTo(204);
		Map<String, String[]> unusable = unusableHeaders();
		String before = icons();

		for (Map.Entry<String, String[]> entry : unusable.entrySet()) {
			assertUnauthorized(entry.getKey(), get(pathOf(userId(ID)), entry.getValue()));
			// その番号の人がいるかどうかも教えない
			assertUnauthorized(entry.getKey(), get(pathOf(Long.MAX_VALUE), entry.getValue()));
			assertUnauthorized(entry.getKey(), changeIcon(entry.getValue()));
		}
		assertThat(icons()).isEqualTo(before);
		assertThat(savedFiles()).hasSize(2);
	}

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからはログインした本人でも替えられない(String header, String value) throws Exception {
		HttpResponse<String> response = changeIcon("Authorization", "Bearer " + hana, header, value);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(savedFiles()).isEmpty();
	}

	// ---- 道具 ----

	private static String pathOf(long id) {
		return "/api/users/" + id + "/icon";
	}

	private HttpResponse<byte[]> getIcon(long id, String token) throws Exception {
		return sendForBytes(HttpRequest.newBuilder(uri(pathOf(id))), bearer(token));
	}

	private HttpResponse<String> changeIcon(String... headers) throws Exception {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.writeBytes(("--x\r\nContent-Disposition: form-data; name=\"icon\"; filename=\"icon.jpg\"\r\n"
				+ "Content-Type: image/jpeg\r\n\r\n")
			.getBytes(StandardCharsets.UTF_8));
		body.writeBytes(ICON);
		body.writeBytes("\r\n--x--\r\n".getBytes(StandardCharsets.UTF_8));
		return send(HttpRequest.newBuilder(uri(MY_ICON))
			.header("Content-Type", "multipart/form-data; boundary=x")
			.PUT(BodyPublishers.ofByteArray(body.toByteArray())), headers);
	}

	/** 替える窓口を通さずに、アイコンがある状態を作る。 */
	private void putIcon(String loginId, String fileName, byte[] image) throws Exception {
		Files.write(PHOTO_DIR.resolve(fileName), image);
		assertThat(db.sql("update users set icon_path = ? where login_id = ?").params(fileName, loginId).update())
			.isOne();
	}

	private String icons() {
		return db.sql("select string_agg(id || ' ' || coalesce(icon_path, ''), ',' order by id) from users")
			.query(String.class)
			.single();
	}

	private static void assertIcon(HttpResponse<byte[]> response, byte[] expected) {
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().firstValue("Content-Type")).hasValue("image/jpeg");
		assertThat(response.body()).isEqualTo(expected);
	}

	private static void assertNoIcon(HttpResponse<byte[]> response) {
		assertThat(response.statusCode()).isEqualTo(204);
		assertThat(response.body()).isEmpty();
	}

}
