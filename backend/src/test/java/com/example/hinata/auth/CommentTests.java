package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** 投稿の詳細（GET /api/posts/{id}）と、コメントを書く窓口（POST /api/posts/{id}/comments）の、受け入れ条件の API の分。 */
class CommentTests extends PostApiTestSupport {

	private static final String COMMENT = "火を弱めると、くずれにくいですよ";

	// ---- C1 読む ----

	@Test
	void C1_詳細に投稿とその投稿のコメントだけが古い順に全部出る() throws Exception {
		JsonNode created = createdPost(hana, DISH, BODY);
		long target = created.get("id").asLong();
		long another = createdPost(ken, DISH, BODY).get("id").asLong();
		comment(ken, target, "1 番目");
		comment(ken, another, "ほかの投稿");
		comment(hana, target, "2 番目");
		// 日時を番号と逆にしても、書いた順（番号の順）のまま
		db.sql("update comments set created_at = now() - make_interval(hours => id::int % 1000)").update();

		JsonNode detail = detail(ken, target);

		assertPost(detail.get("post"), NAME, DISH, BODY, false);
		assertThat(imageIdsOf(detail.get("post"))).isEqualTo(imageIdsOf(created)).hasSize(1);
		assertThat(detail.get("post").get("commentCount").asInt()).isEqualTo(2);
		List<JsonNode> comments = commentsOf(detail);
		assertThat(comments).hasSize(2);
		assertComment(comments.get(0), OTHER_NAME, "1 番目", true);
		assertComment(comments.get(1), NAME, "2 番目", false);
	}

	@Test
	void C1_一覧と人の一覧に投稿ごとの件数が出る() throws Exception {
		List<Long> posts = insertPosts(3);
		comment(hana, posts.get(0), COMMENT);
		comment(ken, posts.get(0), COMMENT);
		comment(ken, posts.get(2), COMMENT);

		assertThat(countsOf(page(ken, ""))).containsExactly(1, 0, 2);
		assertThat(countsOf(JSON.readTree(get("/api/users/" + userId(ID) + "/posts", bearer(ken)).body())))
			.containsExactly(1, 0, 2);
	}

	@Test
	void 一覧と詳細のSQLの回数はコメントや投稿が増えても変わらない() throws Exception {
		long first = insertPosts(1).getFirst();
		comment(ken, first, COMMENT);
		int listForOne = sqlCount(() -> page(hana, ""));
		int detailForOne = sqlCount(() -> detail(hana, first));

		insertPosts(9);
		for (int i = 0; i < 5; i++) {
			comment(hana, first, COMMENT);
		}

		assertThat(listForOne).isPositive();
		assertThat(detailForOne).isPositive();
		assertThat(sqlCount(() -> page(hana, ""))).isEqualTo(listForOne);
		assertThat(sqlCount(() -> detail(hana, first))).isEqualTo(detailForOne);
	}

	// ---- C2 書く ----

	@Test
	void C2_書くと本人の名前で残り前後の空白を除き改行はLFにそろう() throws Exception {
		long target = insertPosts(1).getFirst();

		JsonNode created = comment(ken, target, "　 1 行目\r\n2 行目 \n");

		assertComment(created, OTHER_NAME, "1 行目\n2 行目", true);
		assertThat(commentsOf(detail(ken, target))).containsExactly(created);
	}

	@Test
	void ほかの人の番号や投稿の番号を付けて送っても本人がその投稿に書いた物になる() throws Exception {
		List<Long> posts = insertPosts(2);

		HttpResponse<String> response = post(pathOf(posts.get(0)) + "?userId=" + userId(ID), Map.of("body", COMMENT,
				"userId", userId(ID), "postId", posts.get(1), "authorName", NAME), bearer(ken));

		assertComment(created(response), OTHER_NAME, COMMENT, true);
		assertThat(rows()).containsExactly(posts.get(0) + " " + userId(OTHER_ID));
	}

	// ---- C3 入力の決まり ----

	@Test
	void C3_200文字ちょうどまで書けて絵文字も1文字と数え1文字でも超えたら断る() throws Exception {
		long target = insertPosts(1).getFirst();
		comment(ken, target, "🍳".repeat(200));

		assertThat(write(ken, target, "🍳".repeat(201)).statusCode()).isEqualTo(400);

		assertThat(rows()).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "　", "\n\t", "\u200b", "a\u0000b" })
	void C3_空や空白だけや使えない文字は断る(String body) throws Exception {
		long target = insertPosts(1).getFirst();
		int linesBefore = logLines().size();

		assertThat(write(ken, target, body).statusCode()).isEqualTo(400);

		assertThat(rows()).isEmpty();
		assertThat(eventLines(linesBefore, "input_refused")).singleElement()
			.satisfies(line -> assertThat(line.get("fields").asString()).isEqualTo("body"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"body\":null}", "{\"body\":1}", "{\"body\":", "" })
	void C3_項目が無い時や形が違う時は断る(String json) throws Exception {
		long target = insertPosts(1).getFirst();

		assertThat(postRaw(pathOf(target), json, bearer(ken)).statusCode()).isEqualTo(400);

		assertThat(rows()).isEmpty();
	}

	// ---- C8 無い投稿 ----

	@Test
	void C8_無い投稿や消えた投稿は読むのも書くのも404() throws Exception {
		long gone = insertPosts(1).getFirst();
		assertThat(db.sql("delete from posts where id = ?").param(gone).update()).isOne();

		for (long missing : new long[] { gone, 0, -1, Long.MAX_VALUE }) {
			assertThat(get(POSTS + "/" + missing, bearer(ken)).statusCode()).as("読む %d", missing).isEqualTo(404);
			assertThat(write(ken, missing, COMMENT).statusCode()).as("書く %d", missing).isEqualTo(404);
		}
		assertThat(get(POSTS + "/abc", bearer(ken)).statusCode()).isEqualTo(400);
		assertThat(rows()).isEmpty();
	}

	// ---- C10 断る ----

	@Test
	void C10_ログインしていない人や使えないtokenでは読めず書けない() throws Exception {
		long target = insertPosts(1).getFirst();
		// 正しい人なら通る
		comment(ken, target, COMMENT);

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			String[] headers = entry.getValue();
			assertUnauthorized(entry.getKey(), get(POSTS + "/" + target, headers));
			assertUnauthorized(entry.getKey(), post(pathOf(target), Map.of("body", COMMENT), headers));
			assertUnauthorized(entry.getKey(), post(pathOf(Long.MAX_VALUE), Map.of("body", ""), headers));
		}
		assertThat(rows()).hasSize(1);
	}

	@Test
	void 外のサイトからは書けない() throws Exception {
		long target = insertPosts(1).getFirst();

		assertThat(post(pathOf(target), Map.of("body", COMMENT), "Authorization", "Bearer " + ken, "Origin",
				"http://evil.example").statusCode()).isEqualTo(403);

		assertThat(rows()).isEmpty();
	}

	// ---- ログ ----

	@Test
	void コメントと料理名と名前とtokenをログに残さない(CapturedOutput output) throws Exception {
		String dish = "himitsuryori";
		String body = "himitsukomento";
		String name = "himitsunamae";
		rename(ID, name);
		long target = createdPost(hana, dish, BODY).get("id").asLong();
		int linesBefore = logLines().size();

		comment(hana, target, body);
		detail(hana, target);
		assertThat(write(hana, target, body.repeat(20)).statusCode()).isEqualTo(400);
		assertThat(postRaw(pathOf(target), "{\"body\":\"" + body, bearer(hana)).statusCode()).isEqualTo(400);
		assertThat(write(hana, Long.MAX_VALUE, body).statusCode()).isEqualTo(404);

		assertThat(requestLines(linesBefore)).extracting(line -> line.get("route").asString())
			.containsExactly("/api/posts/{id}/comments", "/api/posts/{id}", "/api/posts/{id}/comments",
					"/api/posts/{id}/comments", "/api/posts/{id}/comments");
		assertNotLogged(output, linesBefore, dish, body, name, hana);
	}

	// ---- API を呼ぶ ----

	private static String pathOf(long postId) {
		return POSTS + "/" + postId + "/comments";
	}

	private HttpResponse<String> write(String token, long postId, String body) throws Exception {
		return post(pathOf(postId), Map.of("body", body), bearer(token));
	}

	private JsonNode comment(String token, long postId, String body) throws Exception {
		return created(write(token, postId, body));
	}

	private JsonNode detail(String token, long postId) throws Exception {
		HttpResponse<String> response = get(POSTS + "/" + postId, bearer(token));
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode detail = JSON.readTree(response.body());
		assertThat(detail.propertyNames()).containsExactlyInAnyOrder("post", "comments");
		return detail;
	}

	// ---- 結果を見る ----

	private static List<JsonNode> commentsOf(JsonNode detail) {
		assertThat(detail.get("comments").isArray()).isTrue();
		List<JsonNode> comments = new ArrayList<>();
		detail.get("comments").forEach(comments::add);
		return comments;
	}

	/** 決めた項目だけで、ログイン ID などの余分な物は返さない。書いた人の番号が合うかは ProfileTests。 */
	private static void assertComment(JsonNode comment, String authorName, String body, boolean mine) {
		assertThat(comment.propertyNames()).containsExactlyInAnyOrder("id", "authorId", "authorName", "body",
				"createdAt", "mine");
		assertThat(comment.get("id").isIntegralNumber()).isTrue();
		assertThat(comment.get("authorId").isIntegralNumber()).isTrue();
		assertThat(comment.get("authorName").asString()).isEqualTo(authorName);
		assertThat(comment.get("body").asString()).isEqualTo(body);
		assertThat(comment.get("mine").asBoolean()).isEqualTo(mine);
		createdAtOf(comment);
	}

	private static List<Integer> countsOf(JsonNode page) {
		return postsOf(page).stream().map(post -> post.get("commentCount").asInt()).toList();
	}

	private List<String> rows() {
		return db.sql("select post_id || ' ' || user_id from comments order by id").query(String.class).list();
	}

	private interface Call {

		void run() throws Exception;

	}

	private static int sqlCount(Call call) throws Exception {
		SqlCounter.COUNT.set(0);
		call.run();
		return SqlCounter.COUNT.get();
	}

}
