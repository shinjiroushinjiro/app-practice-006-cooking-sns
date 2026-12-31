package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** 1 人の投稿の一覧（GET /api/users/{id}/posts）。自分のページの受け入れ条件 M1・M2・M3・M7 の、API の分。 */
class UserPostsTests extends PostApiTestSupport {

	// ---- M1 その人の投稿だけ ----

	@Test
	void M1_指定した人の投稿だけを新しい順に返す() throws Exception {
		long first = createdPost(hana, "一番目", "一の感想").get("id").asLong();
		createdPost(ken, "けんの料理", "けんの感想");
		JsonNode last = createdPost(hana, "三番目", "三の感想");

		List<JsonNode> posts = postsOf(pageOf(ID, hana, ""));

		assertThat(idsOf(posts)).containsExactly(last.get("id").asLong(), first);
		assertPost(posts.get(0), NAME, "三番目", "三の感想", true);
		assertPost(posts.get(1), NAME, "一番目", "一の感想", true);
		assertThat(imageIdsOf(posts.get(0))).isEqualTo(imageIdsOf(last)).hasSize(1);
	}

	@Test
	void ほかの人の投稿も見られるがmineにはならない() throws Exception {
		createdPost(hana, DISH, BODY);
		createdPost(ken, "けんの料理", "けんの感想");

		List<JsonNode> posts = postsOf(pageOf(ID, ken, ""));

		assertThat(posts).hasSize(1);
		assertPost(posts.getFirst(), NAME, DISH, BODY, false);
	}

	@Test
	void 同じ名前の別の人の投稿は混ざらない() throws Exception {
		rename(OTHER_ID, NAME);
		createdPost(ken, "けんの料理", "けんの感想");
		createdPost(hana, DISH, BODY);

		List<JsonNode> posts = postsOf(pageOf(ID, hana, ""));

		assertThat(posts).hasSize(1);
		assertPost(posts.getFirst(), NAME, DISH, BODY, true);
	}

	// ---- M2 10 件ずつ ----

	@ParameterizedTest
	@CsvSource({ "9,9,false", "10,10,false", "11,10,true" })
	void M2_一度に最大10件で続きがある時だけhasMoreになる(int total, int shown, boolean more) throws Exception {
		List<Long> newestFirst = insertPosts(total).reversed();
		// ほかの人の投稿があっても、件数にも続きにも数えない
		createdPost(ken, "けんの料理", "けんの感想");

		JsonNode page = pageOf(ID, hana, "");

		assertThat(idsOf(postsOf(page))).containsExactlyElementsOf(newestFirst.subList(0, shown));
		assertThat(hasMore(page)).isEqualTo(more);
	}

	@ParameterizedTest
	@CsvSource({ "11,1,false", "20,10,false", "21,10,true" })
	void M2_beforeを付けると続きだけを返す(int total, int shown, boolean more) throws Exception {
		createdPost(ken, "けんの料理", "けんの感想");
		List<Long> newestFirst = insertPosts(total).reversed();

		JsonNode next = pageOf(ID, hana, "?before=" + newestFirst.get(9));

		assertThat(idsOf(postsOf(next))).containsExactlyElementsOf(newestFirst.subList(10, 10 + shown));
		assertThat(hasMore(next)).isEqualTo(more);
	}

	@Test
	void SQLの回数は投稿が1件でも10件でも変わらない() throws Exception {
		insertImages(insertPosts(1).getFirst(), 1);
		SqlCounter.COUNT.set(0);
		assertThat(postsOf(pageOf(ID, hana, ""))).hasSize(1);
		int forOne = SqlCounter.COUNT.get();

		for (long postId : insertPosts(9)) {
			insertImages(postId, 4);
		}
		SqlCounter.COUNT.set(0);
		assertThat(postsOf(pageOf(ID, hana, ""))).hasSize(10);

		// 0 回だと、数えられていないのに成功してしまう
		assertThat(forOne).isPositive();
		assertThat(SqlCounter.COUNT.get()).isEqualTo(forOne);
	}

	// ---- M3 0 件 ----

	@Test
	void M3_投稿が無い人はほかの人の投稿があっても空の一覧を返す() throws Exception {
		createdPost(ken, "けんの料理", "けんの感想");

		assertEmpty(pageOf(ID, hana, ""));
	}

	@Test
	void いない人の番号なら空の一覧を返す() throws Exception {
		createdPost(hana, DISH, BODY);

		for (long id : new long[] { Long.MAX_VALUE, 0, -1 }) {
			assertEmpty(readPage(get("/api/users/" + id + "/posts", bearer(hana))));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1.5", "9223372036854775808" })
	void 番号が数字でない時や桁あふれの時は断る(String id) throws Exception {
		assertThat(get("/api/users/" + id + "/posts", bearer(hana)).statusCode()).isEqualTo(400);
	}

	// ---- M7 ログインしていない人 ----

	@Test
	void M7_ログインしていない人や使えないtokenでは読めない() throws Exception {
		createdPost(hana, DISH, BODY);

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			assertUnauthorized(entry.getKey(), get(pathOf(ID), entry.getValue()));
		}
	}

	// ---- 道具 ----

	private String pathOf(String loginId) {
		return "/api/users/" + userId(loginId) + "/posts";
	}

	private JsonNode pageOf(String loginId, String token, String query) throws Exception {
		return readPage(get(pathOf(loginId) + query, bearer(token)));
	}

	private static JsonNode readPage(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode page = JSON.readTree(response.body());
		assertThat(page.propertyNames()).containsExactlyInAnyOrder("posts", "hasMore");
		return page;
	}

	private static void assertEmpty(JsonNode page) {
		assertThat(postsOf(page)).isEmpty();
		assertThat(hasMore(page)).isFalse();
	}

}
