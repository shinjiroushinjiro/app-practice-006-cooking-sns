package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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

/** 投稿が見られた人数。受け入れ条件 V1〜V6 の、API の分。 */
class ViewTests extends PostApiTestSupport {

	private static final String THIRD_ID = "miki01";

	// ---- 数える ----

	@Test
	void V1_V2_見た人の数だけ増え同じ人は何回見ても1人() throws Exception {
		long target = createdPost(hana, DISH, BODY).get("id").asLong();
		long another = createdPost(hana, DISH, BODY).get("id").asLong();
		assertThat(viewCount(hana, target)).isZero();

		view(ken, target);
		view(ken, target);
		assertThat(viewCount(hana, target)).isEqualTo(1);

		view(loginAsThird(), target);
		assertThat(viewCount(hana, target)).isEqualTo(2);
		assertThat(viewCount(hana, another)).isZero();
	}

	@Test
	void V3_自分の投稿を自分で見ても数えない() throws Exception {
		long target = createdPost(hana, DISH, BODY).get("id").asLong();

		view(hana, target);

		assertThat(rows()).isEmpty();
		assertThat(viewCount(hana, target)).isZero();
	}

	@Test
	void 同時に何度も届いても1人1回になりどれも失敗しない() throws Exception {
		long target = insertPosts(1).getFirst();
		String third = loginAsThird();
		List<Callable<Integer>> calls = new ArrayList<>();
		for (int i = 0; i < 16; i++) {
			String token = (i % 2 == 0) ? third : ken;
			calls.add(() -> put(target, "", bearer(token)).statusCode());
		}

		try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
			for (Future<Integer> status : threads.invokeAll(calls)) {
				assertThat(status.get()).isEqualTo(204);
			}
		}

		assertThat(rows()).containsExactlyInAnyOrder(row(OTHER_ID, target), row(THIRD_ID, target));
	}

	// ---- 見せるのは本人だけ ----

	@Test
	void V4_人数はどの窓口でも投稿した本人にだけ返す() throws Exception {
		long target = createdPost(hana, DISH, BODY).get("id").asLong();
		view(ken, target);
		// 「保存した料理」の窓口も確かめるため、2 人とも保存する
		for (String token : List.of(hana, ken)) {
			assertThat(send(HttpRequest.newBuilder(uri(POSTS + "/" + target + "/pin")).PUT(BodyPublishers.noBody()),
					bearer(token)).statusCode()).isEqualTo(204);
		}

		for (String path : List.of(POSTS, POSTS + "?q=" + URLEncoder.encode(DISH, StandardCharsets.UTF_8),
				POSTS + "/" + target, "/api/users/" + userId(ID) + "/posts", ME + "/pins")) {
			JsonNode own = onlyPost(path, hana);
			assertThat(own.get("viewCount").asLong()).as("本人 " + path).isEqualTo(1);
			JsonNode others = onlyPost(path, ken);
			assertThat(others.get("viewCount").isNull()).as("ほかの人 " + path).isTrue();
		}
	}

	@Test
	void V4_送った返事から初めてか自分の投稿かを見分けられない() throws Exception {
		long target = insertPosts(1).getFirst();

		for (String token : List.of(ken, ken, hana)) {
			HttpResponse<String> response = put(target, "", bearer(token));
			assertThat(response.statusCode()).isEqualTo(204);
			assertThat(response.body()).isEmpty();
		}
	}

	@Test
	void 引数でほかの人の番号を渡しても本人が見たことになる() throws Exception {
		long target = insertPosts(1).getFirst();
		loginAsThird();
		long third = userId(THIRD_ID);

		assertThat(put(target, "?userId=" + third + "&viewerId=" + third + "&user_id=" + third, bearer(ken)).statusCode())
			.isEqualTo(204);

		assertThat(rows()).containsExactly(row(OTHER_ID, target));
	}

	// ---- 消す・断る ----

	@Test
	void V5_投稿を消すとその投稿の記録だけが一緒に消える() throws Exception {
		long target = createdPost(hana, DISH, BODY).get("id").asLong();
		long another = createdPost(hana, DISH, BODY).get("id").asLong();
		view(ken, target);
		view(ken, another);

		assertThat(send(HttpRequest.newBuilder(uri(POSTS + "/" + target)).DELETE(), bearer(hana)).statusCode())
			.isEqualTo(204);

		assertThat(rows()).containsExactly(row(OTHER_ID, another));
	}

	@Test
	void 無い投稿は404になり何も残らない() throws Exception {
		for (long missing : new long[] { 0, -1, Long.MAX_VALUE }) {
			assertThat(put(missing, "", bearer(ken)).statusCode()).as("%d", missing).isEqualTo(404);
		}
		assertThat(rows()).isEmpty();
	}

	@Test
	void V6_ログインしていない人や使えないtokenでは記録できない() throws Exception {
		long target = insertPosts(1).getFirst();

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			assertUnauthorized(entry.getKey(), put(target, "", entry.getValue()));
		}
		assertThat(rows()).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Sec-Fetch-Site,cross-site" })
	void 外のサイトからは記録できない(String header, String value) throws Exception {
		long target = insertPosts(1).getFirst();

		assertThat(put(target, "", "Authorization", "Bearer " + ken, header, value).statusCode()).isEqualTo(403);

		assertThat(rows()).isEmpty();
	}

	// ---- API を呼ぶ ----

	private HttpResponse<String> put(long postId, String query, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(POSTS + "/" + postId + "/view" + query)).PUT(BodyPublishers.noBody()),
				headers);
	}

	private void view(String token, long postId) throws Exception {
		assertThat(put(postId, "", bearer(token)).statusCode()).isEqualTo(204);
	}

	private String loginAsThird() throws Exception {
		assertThat(register(THIRD_ID, PASSWORD).statusCode()).isEqualTo(201);
		return accessTokenOf(login(THIRD_ID, PASSWORD));
	}

	private long viewCount(String token, long postId) throws Exception {
		JsonNode count = onlyPost(POSTS + "/" + postId, token).get("viewCount");
		assertThat(count.isIntegralNumber()).isTrue();
		return count.asLong();
	}

	/** 返事に入っている、ただ 1 つの投稿。項目が無い時は失敗する。 */
	private JsonNode onlyPost(String path, String token) throws Exception {
		HttpResponse<String> response = get(path, bearer(token));
		assertThat(response.statusCode()).as(path).isEqualTo(200);
		List<JsonNode> posts = JSON.readTree(response.body()).findParents("viewCount");
		assertThat(posts).as(path).hasSize(1);
		return posts.getFirst();
	}

	// ---- DB を見る ----

	private List<String> rows() {
		return db.sql("select user_id || ' ' || post_id from post_views order by user_id, post_id")
			.query(String.class)
			.list();
	}

	private String row(String loginId, long postId) {
		return userId(loginId) + " " + postId;
	}

}
