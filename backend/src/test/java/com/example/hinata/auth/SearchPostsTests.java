package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** キーワードで探す（GET /api/posts?q=）。受け入れ条件 K1〜K5・K7〜K9 の、API の分。 */
class SearchPostsTests extends PostApiTestSupport {

	@Test
	void K1_料理名か感想に入っている投稿だけを新しい順に返し書いた人の名前では探さない() throws Exception {
		long inDish = insert(ID, "肉じゃが", "甘めです");
		long inBody = insert(OTHER_ID, "カレー", "肉じゃがの残りで作りました");
		insert(ID, "みそ汁", "だしを変えました");

		List<JsonNode> posts = postsOf(page(hana, query("肉じゃが")));

		assertThat(idsOf(posts)).containsExactly(inBody, inDish);
		assertPost(posts.get(0), OTHER_NAME, "カレー", "肉じゃがの残りで作りました", false);
		assertPost(posts.get(1), NAME, "肉じゃが", "甘めです", true);
		assertThat(postsOf(page(hana, query(OTHER_NAME)))).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "pasta,Pasta", "ＰＡＳＴＡ,pasta", "ﾊﾟｽﾀ,パスタ", "パスタ,ﾊﾟｽﾀ", "１００,100ｇ", "'　パスタ ',トマトパスタ" })
	void K1_大文字と小文字や全角と半角は同じとみなし前後の空白は除く(String word, String dishName) throws Exception {
		long id = insert(ID, dishName, "感想");
		insert(ID, "みそ汁", "感想");

		assertThat(idsOf(postsOf(page(hana, query(word))))).containsExactly(id);
	}

	@Test
	void K2_10件ずつ返し続きも同じ言葉の投稿だけになる() throws Exception {
		List<Long> newestFirst = insertPosts(11).reversed();
		insert(ID, "みそ汁", "だしを変えました");

		JsonNode first = page(hana, query("料理"));
		JsonNode next = page(hana, query("料理") + "&before=" + newestFirst.get(9));

		assertThat(idsOf(postsOf(first))).containsExactlyElementsOf(newestFirst.subList(0, 10));
		assertThat(hasMore(first)).isTrue();
		assertThat(idsOf(postsOf(next))).containsExactly(newestFirst.get(10));
		assertThat(hasMore(next)).isFalse();
	}

	@Test
	void K3_1件も無い時は空の一覧を返す() throws Exception {
		insert(ID, "みそ汁", "だしを変えました");

		JsonNode found = page(hana, query("肉じゃが"));

		assertThat(postsOf(found)).isEmpty();
		assertThat(hasMore(found)).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "　 　" })
	void K4_空や空白だけなら全部の一覧を返す(String word) throws Exception {
		List<Long> newestFirst = insertPosts(2).reversed();

		assertThat(idsOf(postsOf(page(hana, query(word))))).containsExactlyElementsOf(newestFirst);
	}

	@ParameterizedTest
	@ValueSource(strings = { "%", "_", "\\", "'", "' or '1'='1", "#{word}", ".*", "<script>" })
	void K5_記号はただの文字として探す(String word) throws Exception {
		insert(ID, "みそ汁", "だしを変えました");
		long id = insert(ID, "肉じゃが", "前" + word + "後");

		assertThat(idsOf(postsOf(page(hana, query(word))))).containsExactly(id);
	}

	@Test
	void K7_50文字までは探し51文字は断る() throws Exception {
		// 絵文字 1 つは 1 文字
		long id = insert(ID, "🍳".repeat(50), "感想");

		assertThat(idsOf(postsOf(page(hana, query("🍳".repeat(50)))))).containsExactly(id);
		assertThat(get(POSTS + query("🍳".repeat(51)), bearer(hana)).statusCode()).isEqualTo(400);
		assertThat(get(POSTS + query("a\0b"), bearer(hana)).statusCode()).isEqualTo(400);
	}

	@Test
	void K8_ログインしていない人や使えないtokenでは探せない() throws Exception {
		insert(ID, "肉じゃが", "甘めです");

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			assertUnauthorized(entry.getKey(), get(POSTS + query("肉じゃが"), entry.getValue()));
		}
	}

	@Test
	void K9_探した言葉は断った時もログに残さない(CapturedOutput output) throws Exception {
		int linesBefore = logLines().size();
		String word = "himitsunokotoba";

		page(hana, query(word));
		HttpResponse<String> refused = get(POSTS + query(word.repeat(4)), bearer(hana));

		assertThat(refused.statusCode()).isEqualTo(400);
		assertThat(refused.body()).doesNotContain(word);
		assertThat(requestLines(linesBefore)).hasSize(2)
			.allSatisfy(line -> assertThat(line.get("route").asString()).isEqualTo(POSTS));
		assertThat(eventLines(linesBefore, "input_refused")).singleElement()
			.satisfies(line -> assertThat(line.get("fields").asString()).isEqualTo("q"));
		assertNotLogged(output, linesBefore, word);
	}

	private static String query(String word) {
		return "?q=" + URLEncoder.encode(word, StandardCharsets.UTF_8);
	}

	/** 写真の無い投稿を直接入れて、番号を返す。 */
	private long insert(String loginId, String dishName, String body) {
		return db.sql("insert into posts (user_id, dish_name, body) values (?, ?, ?) returning id")
			.params(userId(loginId), dishName, body)
			.query(Long.class)
			.single();
	}

}
