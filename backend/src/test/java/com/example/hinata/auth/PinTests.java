package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;

/** 投稿を保存する（ピン止め）。受け入れ条件 B1〜B6・B8・B10 の、API の分。ほかの人に見えないこと（B7）は PinPrivacyTests。 */
class PinTests extends PostApiTestSupport {

	private static final String MY_PINS = ME + "/pins";

	// ---- B1・B2 保存する・やめる ----

	@Test
	void B1_B2_保存するとその投稿だけがpinnedになりやめると戻る() throws Exception {
		long target = createdPost(hana, DISH, BODY).get("id").asLong();
		long another = createdPost(hana, DISH, BODY).get("id").asLong();
		assertThat(pinnedIds(ken)).isEmpty();

		pin(ken, target);

		assertThat(pinnedIds(ken)).containsExactly(target);
		JsonNode detail = JSON.readTree(get(POSTS + "/" + target, bearer(ken)).body()).get("post");
		assertThat(detail.get("pinned").asBoolean()).isTrue();
		assertPost(detail, NAME, DISH, BODY, false);

		pin(ken, another);
		unpin(ken, target);

		assertThat(pinnedIds(ken)).containsExactly(another);
		assertThat(idsOf(postsOf(pins(ken, "")))).containsExactly(another);
	}

	// ---- B3・B5 保存した投稿の一覧 ----

	@Test
	void B3_保存した順ではなく投稿の新しい順に一覧と同じ形で返す() throws Exception {
		long old = createdPost(hana, DISH, BODY, PHOTO).get("id").asLong();
		insertPosts(1);
		long recent = createdPost(ken, "けんの料理", "けんの感想").get("id").asLong();
		pin(ken, recent);
		pin(ken, old);

		List<JsonNode> posts = postsOf(pins(ken, ""));

		assertThat(idsOf(posts)).containsExactly(recent, old);
		assertPost(posts.get(0), OTHER_NAME, "けんの料理", "けんの感想", true);
		assertPost(posts.get(1), NAME, DISH, BODY, false);
		assertThat(imageIdsOf(posts.get(1))).hasSize(1);
		assertThat(posts).allSatisfy(post -> assertThat(post.get("pinned").asBoolean()).isTrue());
	}

	@Test
	void B3_10件ずつ返し最後に見た投稿の保存をやめても続きがずれない() throws Exception {
		List<Long> newestFirst = insertPosts(21).reversed();
		for (long post : newestFirst) {
			pin(ken, post);
		}
		// 保存していない投稿は、件数にも続きにも数えない
		insertPosts(3);

		JsonNode first = pins(ken, "");
		assertThat(idsOf(postsOf(first))).containsExactlyElementsOf(newestFirst.subList(0, 10));
		assertThat(hasMore(first)).isTrue();

		unpin(ken, newestFirst.get(9));
		JsonNode second = pins(ken, "?before=" + newestFirst.get(9));
		assertThat(idsOf(postsOf(second))).containsExactlyElementsOf(newestFirst.subList(10, 20));
		assertThat(hasMore(second)).isTrue();

		JsonNode last = pins(ken, "?before=" + newestFirst.get(19));
		assertThat(idsOf(postsOf(last))).containsExactly(newestFirst.get(20));
		assertThat(hasMore(last)).isFalse();
	}

	@Test
	void B5_1件も保存していなければ空の一覧を返す() throws Exception {
		insertPosts(2);

		JsonNode found = pins(ken, "");

		assertThat(postsOf(found)).isEmpty();
		assertThat(hasMore(found)).isFalse();
	}

	@Test
	void 一覧と保存した投稿のSQLの回数は件数が増えても変わらない() throws Exception {
		pin(hana, insertPosts(1).getFirst());
		int forOne = sqlCount(1);

		for (long post : insertPosts(9)) {
			pin(hana, post);
		}

		assertThat(forOne).isPositive();
		assertThat(sqlCount(10)).isEqualTo(forOne);
	}

	// ---- B6 投稿を消す ----

	@Test
	void B6_投稿を消すとその投稿の保存だけが一緒に消える() throws Exception {
		long target = createdPost(hana, DISH, BODY).get("id").asLong();
		long another = createdPost(hana, DISH, BODY).get("id").asLong();
		for (String token : List.of(hana, ken)) {
			pin(token, target);
			pin(token, another);
		}

		assertThat(send(HttpRequest.newBuilder(uri(POSTS + "/" + target)).DELETE(), bearer(hana)).statusCode())
			.isEqualTo(204);

		assertThat(rows()).containsExactlyInAnyOrder(row(ID, another), row(OTHER_ID, another));
		assertThat(idsOf(postsOf(pins(ken, "")))).containsExactly(another);
	}

	// ---- B8 二度押し ----

	@Test
	void B8_同じ内容が2回届いても結果は同じ() throws Exception {
		long target = insertPosts(1).getFirst();

		pin(ken, target);
		pin(ken, target);
		assertThat(rows()).containsExactly(row(OTHER_ID, target));

		unpin(ken, target);
		unpin(ken, target);
		assertThat(rows()).isEmpty();
	}

	@Test
	void B8_同時に何度も届いても1人1回になりどれも失敗しない() throws Exception {
		long target = insertPosts(1).getFirst();
		List<Callable<Integer>> calls = new ArrayList<>();
		for (int i = 0; i < 16; i++) {
			String token = (i % 2 == 0) ? hana : ken;
			calls.add(() -> put(target, bearer(token)).statusCode());
		}

		try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
			for (Future<Integer> status : threads.invokeAll(calls)) {
				assertThat(status.get()).isEqualTo(204);
			}
		}

		assertThat(rows()).containsExactlyInAnyOrder(row(ID, target), row(OTHER_ID, target));
	}

	// ---- 断る ----

	@Test
	void 無い投稿や消えた投稿は404になり何も残らない() throws Exception {
		List<Long> posts = insertPosts(2);
		pin(ken, posts.get(0));
		db.sql("delete from posts where id = ?").param(posts.get(0)).update();
		pin(ken, posts.get(1));

		for (long missing : new long[] { posts.get(0), 0, -1, Long.MAX_VALUE }) {
			assertThat(put(missing, bearer(ken)).statusCode()).as("保存 %d", missing).isEqualTo(404);
			assertThat(delete(missing, bearer(ken)).statusCode()).as("やめる %d", missing).isEqualTo(404);
		}

		assertThat(rows()).containsExactly(row(OTHER_ID, posts.get(1)));
	}

	@Test
	void B10_ログインしていない人や使えないtokenでは保存も見ることもできない() throws Exception {
		List<Long> posts = insertPosts(2);
		pin(hana, posts.get(0));

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			String[] headers = entry.getValue();
			assertUnauthorized(entry.getKey(), put(posts.get(1), headers));
			assertUnauthorized(entry.getKey(), delete(posts.get(0), headers));
			assertUnauthorized(entry.getKey(), get(MY_PINS, headers));
			// 投稿が無くても、先にログインを確かめる
			assertUnauthorized(entry.getKey(), put(Long.MAX_VALUE, headers));
		}
		assertThat(rows()).containsExactly(row(ID, posts.get(0)));
	}

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからは保存もやめることもできない(String header, String value) throws Exception {
		List<Long> posts = insertPosts(2);
		pin(hana, posts.get(0));
		String[] headers = { "Authorization", "Bearer " + hana, header, value };

		assertThat(put(posts.get(1), headers).statusCode()).isEqualTo(403);
		assertThat(delete(posts.get(0), headers).statusCode()).isEqualTo(403);

		assertThat(rows()).containsExactly(row(ID, posts.get(0)));
	}

	// ---- API を呼ぶ ----

	private HttpResponse<String> put(long postId, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(pathOf(postId))).PUT(BodyPublishers.noBody()), headers);
	}

	private HttpResponse<String> delete(long postId, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(pathOf(postId))).DELETE(), headers);
	}

	private static String pathOf(long postId) {
		return POSTS + "/" + postId + "/pin";
	}

	private void pin(String token, long postId) throws Exception {
		assertDone(put(postId, bearer(token)));
	}

	private void unpin(String token, long postId) throws Exception {
		assertDone(delete(postId, bearer(token)));
	}

	private static void assertDone(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(204);
		assertThat(response.body()).isEmpty();
	}

	private JsonNode pins(String token, String query) throws Exception {
		HttpResponse<String> response = get(MY_PINS + query, bearer(token));
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode page = JSON.readTree(response.body());
		assertThat(page.propertyNames()).containsExactlyInAnyOrder("posts", "hasMore");
		return page;
	}

	/** みんなの一覧で、pinned になっている投稿の番号。 */
	private List<Long> pinnedIds(String token) throws Exception {
		return idsOf(postsOf(page(token, "")).stream().filter(post -> post.get("pinned").asBoolean()).toList());
	}

	/** みんなの一覧と、保存した投稿を 1 回ずつ読んだ時の SQL の回数。 */
	private int sqlCount(int posts) throws Exception {
		SqlCounter.COUNT.set(0);
		assertThat(postsOf(page(hana, ""))).hasSize(posts);
		assertThat(postsOf(pins(hana, ""))).hasSize(posts);
		return SqlCounter.COUNT.get();
	}

	// ---- DB を見る ----

	private List<String> rows() {
		return db.sql("select user_id || ' ' || post_id from pins order by user_id, post_id").query(String.class).list();
	}

	private String row(String loginId, long postId) {
		return userId(loginId) + " " + postId;
	}

}
