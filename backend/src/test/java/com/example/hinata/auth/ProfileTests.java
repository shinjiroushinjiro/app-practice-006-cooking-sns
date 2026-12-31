package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** ほかの人のページと、名前と一言の入力の決まり。受け入れ条件 U1・U5・U7・U10 の、API の分。上書きと漏れは EditProfileTests。 */
class ProfileTests extends PostApiTestSupport {

	private static final String BIO = "和食を練習中です";

	/** 絵文字 1 つ。code point では 1 文字、Java の length() では 2 文字。 */
	private static final String EMOJI = "\uD83C\uDF5B";

	// ---- U1 ほかの人のページ ----

	@Test
	void U1_指定した人の番号と名前と一言を返す() throws Exception {
		db.sql("update users set bio = ? where login_id = ?").params(BIO, OTHER_ID).update();

		assertProfile(get(pathOf(userId(OTHER_ID)), bearer(hana)), userId(OTHER_ID), OTHER_NAME, BIO);
		// 一言をまだ書いていない人と、自分の番号
		assertProfile(get(pathOf(userId(ID)), bearer(hana)), userId(ID), NAME, "");
	}

	@Test
	void U1_投稿とコメントに書いた人の番号が付く() throws Exception {
		// 名前が同じでも、番号で見分けられること
		rename(OTHER_ID, NAME);
		long hanaId = userId(ID);
		long kenId = userId(OTHER_ID);
		JsonNode hanaPost = createdPost(hana, DISH, BODY);
		JsonNode kenPost = createdPost(ken, DISH, BODY);
		long target = hanaPost.get("id").asLong();
		JsonNode comment = created(post(POSTS + "/" + target + "/comments", Map.of("body", "おいしそう"), bearer(ken)));
		created(post(POSTS + "/" + target + "/comments", Map.of("body", "ありがとう"), bearer(hana)));
		JsonNode edited = JSON
			.readTree(put(POSTS + "/" + target, Map.of("dishName", DISH, "body", BODY), bearer(hana)).body());
		JsonNode detail = JSON.readTree(get(POSTS + "/" + target, bearer(ken)).body());
		JsonNode hanaPage = JSON.readTree(get(pathOf(hanaId) + "/posts", bearer(ken)).body());

		assertThat(List.of(authorOf(hanaPost), authorOf(kenPost), authorOf(comment), authorOf(edited)))
			.containsExactly(hanaId, kenId, kenId, hanaId);
		assertThat(postsOf(page(ken, "")).stream().map(ProfileTests::authorOf)).containsExactly(kenId, hanaId);
		assertThat(postsOf(hanaPage).stream().map(ProfileTests::authorOf)).containsExactly(hanaId);
		assertThat(authorOf(detail.get("post"))).isEqualTo(hanaId);
		assertThat(authorOf(detail.get("comments").get(0))).isEqualTo(kenId);
		assertThat(authorOf(detail.get("comments").get(1))).isEqualTo(hanaId);
	}

	// ---- U5 いない人 ----

	@Test
	void U5_いない人の番号は404() throws Exception {
		// 窓口が無い時の 404 と区別する
		assertThat(get(pathOf(userId(ID)), bearer(hana)).statusCode()).isEqualTo(200);

		for (long missing : new long[] { Long.MAX_VALUE, 0, -1 }) {
			assertThat(get(pathOf(missing), bearer(hana)).statusCode()).as("番号 %d", missing).isEqualTo(404);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1.5", "9223372036854775808" })
	void U5_番号が数字でない時や桁あふれの時は断る(String id) throws Exception {
		assertThat(get("/api/users/" + id, bearer(hana)).statusCode()).isEqualTo(400);
	}

	// ---- U7 入力の決まり ----

	@Test
	void U7_上限ちょうどまで入れられ絵文字も1文字と数え1文字でも超えたら断る() throws Exception {
		for (String letter : List.of("あ", EMOJI)) {
			String name = letter.repeat(20);
			String bio = letter.repeat(100);
			assertProfile(edit(name, bio), userId(ID), name, bio);

			assertInputRefused(name + letter, BIO, "name");
			assertInputRefused(NAME, bio + letter, "bio");
		}
		assertInputRefused("あ".repeat(21), "あ".repeat(101), "bio,name");
	}

	@Test
	void U7_前後の空白を除き一言の改行はLFにそろえ空の一言も保存できる() throws Exception {
		assertProfile(edit(" \u3000はな子（架空） ", " 煮物が好き\r\nです\u3000\n"), userId(ID), "はな子（架空）", "煮物が好き\nです");
		assertProfile(edit(NAME, " \u3000\n"), userId(ID), NAME, "");
		assertProfile(edit(NAME, ""), userId(ID), NAME, "");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " \u3000 ", "\u200B", "\u202E" })
	void U7_名前が空や空白だけや見えない文字だけなら断る(String blank) throws Exception {
		assertInputRefused(blank, BIO, "name");
	}

	@Test
	void U7_使えない制御文字が途中にあれば断る() throws Exception {
		for (int codePoint : new int[] { 0x00, 0x09, 0x0A, 0x0D, 0x7F }) {
			assertInputRefused("はな" + Character.toString(codePoint) + "子", BIO, "name");
		}
		for (int codePoint : new int[] { 0x00, 0x0D, 0x1B }) {
			assertInputRefused(NAME, "煮物" + Character.toString(codePoint) + "が好き", "bio");
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"name\":\"はな\"}", "{\"bio\":\"煮物\"}", "{\"name\":null,\"bio\":\"\"}",
			"{\"name\":\"はな\",\"bio\":null}", "{\"name\":123,\"bio\":\"\"}", "{\"name\":\"はな\",\"bio\":true}",
			"{\"name\":\"はな\",\"bio\":\"\"", "" })
	void U7_欄が無い時や文字でない時やJSONとして読めない時は断る(String json) throws Exception {
		String before = users();

		assertThat(putRaw(ME, json, bearer(hana)).statusCode()).isEqualTo(400);

		assertThat(users()).isEqualTo(before);
	}

	// ---- U10 ログインしていない人と、外のサイト ----

	@Test
	void U10_ログインしていない人や使えないtokenでは読めず直せない() throws Exception {
		assertProfile(edit(NAME, BIO), userId(ID), NAME, BIO);
		String path = pathOf(userId(ID));
		Map<String, String[]> unusable = unusableHeaders();
		String before = users();

		for (Map.Entry<String, String[]> entry : unusable.entrySet()) {
			assertUnauthorized(entry.getKey(), get(path, entry.getValue()));
			assertUnauthorized(entry.getKey(), put(ME, Map.of("name", "だれか", "bio", ""), entry.getValue()));
			// 入力が間違っていても、人がいなくても、先にログインを確かめる
			assertUnauthorized(entry.getKey(), putRaw(ME, "{}", entry.getValue()));
			assertUnauthorized(entry.getKey(), get(pathOf(Long.MAX_VALUE), entry.getValue()));
		}
		assertThat(users()).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからはログインした本人でも直せない(String header, String value) throws Exception {
		String before = users();

		HttpResponse<String> response = put(ME, Map.of("name", "だれか", "bio", ""), "Authorization", "Bearer " + hana,
				header, value);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(users()).isEqualTo(before);
	}

	// ---- 道具 ----

	private static String pathOf(long id) {
		return "/api/users/" + id;
	}

	private static long authorOf(JsonNode written) {
		return written.get("authorId").asLong();
	}

	private HttpResponse<String> edit(String name, String bio) throws Exception {
		return put(ME, Map.of("name", name, "bio", bio), bearer(hana));
	}

	private HttpResponse<String> put(String path, Map<String, ?> body, String... headers) throws Exception {
		return putRaw(path, JSON.writeValueAsString(body), headers);
	}

	private HttpResponse<String> putRaw(String path, String body, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(path))
			.header("Content-Type", "application/json")
			.PUT(BodyPublishers.ofString(body)), headers);
	}

	/** 全員の行を、全部の列ごと 1 つの文字にする。 */
	private String users() {
		return db.sql("select string_agg(u::text, ' ' order by id) from users u").query(String.class).single();
	}

	private static void assertProfile(HttpResponse<String> response, long id, String name, String bio) {
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode profile = JSON.readTree(response.body());
		assertThat(profile.propertyNames()).containsExactlyInAnyOrder("id", "name", "bio");
		assertThat(profile.get("id").asLong()).isEqualTo(id);
		assertThat(profile.get("name").asString()).isEqualTo(name);
		assertThat(profile.get("bio").asString()).isEqualTo(bio);
	}

	/** 400 で断り、何も変えず、ログには欄の名前だけを残す。 */
	private void assertInputRefused(String name, String bio, String fields) throws Exception {
		String before = users();
		int linesBefore = logLines().size();

		assertThat(edit(name, bio).statusCode()).isEqualTo(400);

		assertThat(users()).isEqualTo(before);
		List<JsonNode> lines = eventLines(linesBefore, "input_refused");
		assertThat(lines).hasSize(1);
		assertThat(lines.getFirst().get("fields").asString()).isEqualTo(fields);
	}

}
