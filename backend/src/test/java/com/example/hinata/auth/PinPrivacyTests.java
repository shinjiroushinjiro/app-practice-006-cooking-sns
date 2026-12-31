package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** 保存（ピン止め）が、ほかの人に見えず、ほかの人の分を変えないこと。受け入れ条件 B7 の、API の分。 */
class PinPrivacyTests extends PostApiTestSupport {

	private static final String MY_PINS = ME + "/pins";

	// ---- 見えない ----

	/** 見る人を入れ替え、「投稿した本人が保存した」と「自分の投稿を、ほかの人が保存した」の両方を確かめる。 */
	@ParameterizedTest
	@ValueSource(strings = { ID, OTHER_ID })
	void B7_ほかの人が保存してもどの窓口の返事も1文字も変わらない(String viewerId) throws Exception {
		String otherId = viewerId.equals(ID) ? OTHER_ID : ID;
		String viewer = tokenOf(viewerId);
		String other = tokenOf(otherId);
		long mine = createdPost(viewer, DISH, BODY).get("id").asLong();
		long others = createdPost(other, DISH, BODY).get("id").asLong();
		// 見る人も保存している投稿。2 人分の行があっても、二重に出たり消えたりしないこと
		long both = createdPost(viewer, DISH, BODY).get("id").asLong();
		pin(viewer, both);

		// 投稿を返す窓口と、返るはずの投稿
		Map<String, List<Long>> postPaths = new LinkedHashMap<>();
		postPaths.put(POSTS, List.of(both, others, mine));
		postPaths.put(POSTS + "?before=" + both, List.of(others, mine));
		postPaths.put(POSTS + "?q=" + URLEncoder.encode(DISH, StandardCharsets.UTF_8), List.of(both, others, mine));
		postPaths.put(pathOf(mine), List.of(mine));
		postPaths.put(pathOf(others), List.of(others));
		postPaths.put(pathOf(both), List.of(both));
		postPaths.put("/api/users/" + userId(viewerId) + "/posts", List.of(both, mine));
		postPaths.put("/api/users/" + userId(otherId) + "/posts", List.of(others));
		postPaths.put(MY_PINS, List.of(both));
		postPaths.put(MY_PINS + "?before=" + (both + 1), List.of(both));
		// 投稿は返さないが、人の情報を返す窓口
		List<String> peoplePaths = List.of(ME, "/api/users/" + userId(viewerId), "/api/users/" + userId(otherId),
				"/api/users/" + userId(viewerId) + "/icon", "/api/users/" + userId(otherId) + "/icon");

		List<String> paths = new ArrayList<>(postPaths.keySet());
		paths.addAll(peoplePaths);
		Map<String, Answer> before = answers(viewer, paths, mine, both);
		for (long post : new long[] { mine, others, both }) {
			pin(other, post);
		}
		Map<String, Answer> after = answers(viewer, paths, mine, both);

		assertThat(after).isEqualTo(before);
		postPaths.put("直す " + mine, List.of(mine));
		postPaths.put("直す " + both, List.of(both));
		postPaths.forEach((path, ids) -> {
			assertThat(after.get(path).status()).as(path).isEqualTo(200);
			List<JsonNode> posts = JSON.readTree(after.get(path).body()).findParents("pinned");
			assertThat(idsOf(posts)).as(path).containsExactlyElementsOf(ids);
			assertThat(posts).as(path)
				.allSatisfy(post -> assertThat(post.get("pinned").asBoolean()).isEqualTo(post.get("id").asLong() == both));
		});
		assertThat(createdPost(viewer, DISH, BODY).get("pinned").asBoolean()).as("投稿した時").isFalse();
	}

	@Test
	void B7_保存した投稿の一覧にほかの人の分は混ざらず番号を渡しても見えない() throws Exception {
		List<Long> posts = insertPosts(12);
		long mine = posts.getFirst();
		pin(ken, mine);
		// 自分の分より新しい物を 1 ページより多く。混ざれば、中身か hasMore が変わる
		for (long post : posts.subList(1, 12)) {
			pin(hana, post);
		}

		for (String query : List.of("", asUser(ID), asUser(ID) + "&before=" + Long.MAX_VALUE)) {
			HttpResponse<String> response = get(MY_PINS + query, bearer(ken));
			assertThat(response.statusCode()).as(query).isEqualTo(200);
			JsonNode page = JSON.readTree(response.body());
			assertThat(idsOf(postsOf(page))).as(query).containsExactly(mine);
			assertThat(hasMore(page)).as(query).isFalse();
		}
	}

	@Test
	void B7_ほかの人の保存や保存した人を見る窓口は無い() throws Exception {
		long target = insertPosts(1).getFirst();
		pin(hana, target);

		for (String path : List.of("/api/users/" + userId(ID) + "/pins", MY_PINS + "/" + userId(ID),
				pathOf(target) + "/pin", pathOf(target) + "/pins", "/api/pins")) {
			assertThat(get(path, bearer(ken)).statusCode()).as(path).isIn(404, 405);
		}
	}

	@Test
	void B7_保存とやめる時の返事からほかの人の保存を見分けられない() throws Exception {
		long target = insertPosts(1).getFirst();

		List<Answer> nobodyPinned = pinTwiceAndUnpinTwice(ken, target);
		pin(hana, target);
		List<Answer> hanaPinned = pinTwiceAndUnpinTwice(ken, target);

		assertThat(hanaPinned).isEqualTo(nobodyPinned);
		assertThat(hanaPinned).allSatisfy(answer -> {
			assertThat(answer.status()).isEqualTo(204);
			assertThat(answer.body()).isEmpty();
		});
	}

	// ---- 変えない ----

	@Test
	void B7_自分がやめてもほかの人の保存は消えない() throws Exception {
		List<Long> posts = insertPosts(2);
		pin(ken, posts.get(0));
		pin(hana, posts.get(0));
		pin(hana, posts.get(1));

		assertThat(change("DELETE", posts.get(0), "", "", ken).statusCode()).isEqualTo(204);
		// 自分は保存していない投稿
		assertThat(change("DELETE", posts.get(1), "", "", ken).statusCode()).isEqualTo(204);

		assertThat(rows()).containsExactlyInAnyOrder(row(ID, posts.get(0)), row(ID, posts.get(1)));
	}

	@Test
	void B7_引数や本文でほかの人の番号を渡しても本人の分だけが変わる() throws Exception {
		List<Long> posts = insertPosts(2);
		pin(hana, posts.get(0));
		pin(ken, posts.get(0));
		long hanaId = userId(ID);
		String body = JSON.writeValueAsString(Map.of("userId", hanaId, "viewerId", hanaId, "user_id", hanaId));

		assertThat(change("DELETE", posts.get(0), asUser(ID), body, ken).statusCode()).isEqualTo(204);
		assertThat(change("PUT", posts.get(1), asUser(ID), body, ken).statusCode()).isEqualTo(204);

		assertThat(rows()).containsExactlyInAnyOrder(row(ID, posts.get(0)), row(OTHER_ID, posts.get(1)));
	}

	// ---- API を呼ぶ ----

	/** 返事のうち、比べる物。 */
	private record Answer(int status, Map<String, List<String>> headers, String body) {

		/** 時刻と、つなぎ方の見出し（同じ接続を使った回数で変わる）は、保存と関係なく変わるので除く。 */
		static Answer of(HttpResponse<String> response) {
			Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
			headers.putAll(response.headers().map());
			List.of("Date", "Connection", "Keep-Alive").forEach(headers::remove);
			return new Answer(response.statusCode(), headers, response.body());
		}

	}

	/** 読む窓口の全部と、何度呼んでも同じ結果になる書く窓口（スタンプ・同じ中身で直す）の返事。 */
	private Map<String, Answer> answers(String token, List<String> paths, long... ownPosts) throws Exception {
		Map<String, Answer> answers = new LinkedHashMap<>();
		// 書く方を先に呼び、読む方の返事が 1 回目と 2 回目でそろうようにする
		for (long post : ownPosts) {
			answers.put("スタンプ " + post, Answer.of(
					send(HttpRequest.newBuilder(uri(pathOf(post) + "/stamps/like")).PUT(BodyPublishers.noBody()), bearer(token))));
			answers.put("直す " + post, Answer.of(send(HttpRequest.newBuilder(uri(pathOf(post)))
				.header("Content-Type", "application/json")
				.PUT(BodyPublishers.ofString(JSON.writeValueAsString(Map.of("dishName", DISH, "body", BODY)))),
					bearer(token))));
		}
		for (String path : paths) {
			answers.put(path, Answer.of(get(path, bearer(token))));
		}
		return answers;
	}

	private List<Answer> pinTwiceAndUnpinTwice(String token, long postId) throws Exception {
		List<Answer> answers = new ArrayList<>();
		for (String method : List.of("PUT", "PUT", "DELETE", "DELETE")) {
			answers.add(Answer.of(change(method, postId, "", "", token)));
		}
		return answers;
	}

	/** 保存（PUT）か、やめる（DELETE）。本文が空の文字なら、本文を付けない。 */
	private HttpResponse<String> change(String method, long postId, String query, String body, String token)
			throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(uri(pathOf(postId) + "/pin" + query));
		if (body.isEmpty()) {
			request.method(method, BodyPublishers.noBody());
		}
		else {
			request.header("Content-Type", "application/json").method(method, BodyPublishers.ofString(body));
		}
		return send(request, bearer(token));
	}

	private void pin(String token, long postId) throws Exception {
		assertThat(change("PUT", postId, "", "", token).statusCode()).isEqualTo(204);
	}

	private static String pathOf(long postId) {
		return POSTS + "/" + postId;
	}

	/** その人のふりをする引数。 */
	private String asUser(String loginId) {
		long id = userId(loginId);
		return "?userId=" + id + "&viewerId=" + id + "&user_id=" + id;
	}

	private String tokenOf(String loginId) {
		return loginId.equals(ID) ? hana : ken;
	}

	// ---- DB を見る ----

	private List<String> rows() {
		return db.sql("select user_id || ' ' || post_id from pins order by user_id, post_id").query(String.class).list();
	}

	private String row(String loginId, long postId) {
		return userId(loginId) + " " + postId;
	}

}
