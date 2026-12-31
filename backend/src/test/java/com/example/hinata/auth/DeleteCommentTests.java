package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** コメントを消す（DELETE /api/comments/{id}）。書いた本人だけが、その 1 件だけを消せることを確かめる。 */
class DeleteCommentTests extends PostApiTestSupport {

	private static final String COMMENTS = "/api/comments/";

	private static final String COMMENT = "おいしそうですね";

	/** 自動で付く番号や、投稿・利用者の番号と重ならない番号。 */
	private static final long FAR_ID = 1_000_000_000L;

	// ---- 消す ----

	@Test
	void 真ん中のコメントを消すとその1件だけが消えほかは何も変わらない() throws Exception {
		long post = createdId(hana);
		long another = createdId(ken);
		insertStamp(post, ID);
		insertStamp(another, OTHER_ID);
		// 本文も日時も同じにして、番号のほかの物で行を選ぶ間違いも見つける
		insertComment(post, ID);
		insertComment(post, OTHER_ID);
		long target = insertComment(post, ID);
		insertComment(post, ID);
		insertComment(another, ID);
		insertComment(another, OTHER_ID);
		db.sql("update comments set created_at = now() - interval '1 day'").update();
		Saved others = savedExcept(target);
		assertThat(others.comments()).hasSize(5);
		assertThat(others.stamps()).hasSize(2);
		assertThat(others.files()).hasSize(2);

		assertDeleted(hana, target);

		assertThat(saved()).isEqualTo(others);
	}

	// ---- 他人のコメント ----

	@Test
	void 他人のコメントは投稿を書いた人でも消せず書いた本人なら消せる() throws Exception {
		long hanaPost = createdId(hana);
		long kenPost = createdId(ken);
		long kenOnHana = insertComment(hanaPost, OTHER_ID);
		long hanaOnHana = insertComment(hanaPost, ID);
		long hanaOnKen = insertComment(kenPost, ID);

		// 投稿を書いた人が、自分の投稿に付いた他人のコメントを消そうとする
		assertDeleteRefused(hana, kenOnHana);
		assertDeleteRefused(ken, hanaOnKen);
		// 投稿にもコメントにも関係の無い人
		assertDeleteRefused(ken, hanaOnHana);

		// 他人の投稿に書いた物でも、本人なら消せる
		assertDeleted(ken, kenOnHana);
		assertDeleted(hana, hanaOnKen);
		assertDeleted(hana, hanaOnHana);
	}

	@Test
	void 同じ名前の別の人のコメントも消せない() throws Exception {
		rename(OTHER_ID, NAME);
		long post = createdId(hana);
		long hanaComment = insertComment(post, ID);
		long kenComment = insertComment(post, OTHER_ID);
		Saved others = savedExcept(kenComment);

		assertDeleteRefused(ken, hanaComment);
		assertDeleteRefused(hana, kenComment);
		assertDeleted(ken, kenComment);

		assertThat(saved()).isEqualTo(others);
	}

	// ---- 番号の取り違え ----

	@Test
	void 投稿の番号と同じ番号のコメントでも取り違えない() throws Exception {
		long postA = createdId(hana);
		long postB = createdId(hana);
		long postC = createdId(hana);
		// はなさんのコメントの番号は投稿 A と、けんさんのコメントの番号は投稿 C と同じ。どちらも投稿 B に付ける
		insertComment(postA, postB, ID);
		insertComment(postC, postB, OTHER_ID);
		insertComment(FAR_ID + 1, postA, ID);
		insertComment(FAR_ID + 2, postA, OTHER_ID);
		insertComment(FAR_ID + 3, postC, ID);
		insertComment(FAR_ID + 4, postB, ID);
		Saved before = saved();
		Saved others = savedExcept(postA);

		// 投稿 C を書いたのは、はなさんでも、同じ番号のコメントは、けんさんの物
		assertDeleteRefused(hana, postC);
		// 投稿 B はあるが、同じ番号のコメントは無い
		assertThat(delete(hana, postB).statusCode()).isEqualTo(404);
		assertThat(saved()).isEqualTo(before);
		assertDeleted(hana, postA);

		assertThat(saved()).isEqualTo(others);
	}

	@Test
	void 利用者の番号と同じ番号のコメントでも取り違えない() throws Exception {
		long post = createdId(hana);
		// 2 人の番号を、互いに相手のコメントの番号にする
		long kenComment = insertComment(userId(ID), post, OTHER_ID);
		long hanaComment = insertComment(userId(OTHER_ID), post, ID);
		insertComment(FAR_ID + 1, post, ID);
		insertComment(FAR_ID + 2, post, OTHER_ID);
		Saved others = savedExcept(hanaComment);

		assertDeleteRefused(hana, kenComment);
		assertDeleteRefused(ken, hanaComment);
		assertDeleted(hana, hanaComment);

		assertThat(saved()).isEqualTo(others);
	}

	/** 付け足した値は、無視しても（204・403・404）、断っても（400・415）よい。 */
	@ParameterizedTest
	@ValueSource(strings = { "住所", "JSON", "フォーム" })
	void 別の番号や持ち主を混ぜて送っても対象も持ち主も変わらない(String place) throws Exception {
		long post = createdId(hana);
		assertDeleted(hana, insertComment(post, ID));
		long target = insertComment(post, ID);
		long another = insertComment(post, ID);
		long kenComment = insertComment(post, OTHER_ID);
		Saved before = saved();
		Saved others = savedExcept(target);

		// 他人のコメントに、持ち主のふりをする値や、自分のコメントの番号を付ける
		assertThat(deleteWith(place, ken, target, kenComment, userId(ID)).statusCode()).isIn(400, 403, 415);
		assertThat(saved()).isEqualTo(before);
		// 無いコメントに、自分のコメントの番号を付ける
		assertThat(deleteWith(place, hana, Long.MAX_VALUE, another, userId(ID)).statusCode()).isIn(400, 404, 415);
		assertThat(saved()).isEqualTo(before);

		// 自分のコメントに、別のコメントの番号と別の人を付ける
		int status = deleteWith(place, hana, target, another, userId(OTHER_ID)).statusCode();

		assertThat(status).isIn(204, 400, 415);
		assertThat(saved()).isEqualTo((status == 204) ? others : before);
	}

	// ---- 無いコメント ----

	@Test
	void 無い番号やもう消したコメントは404になりほかのコメントは変わらない() throws Exception {
		long post = createdId(hana);
		insertComment(post, ID);
		long target = insertComment(post, ID);
		insertComment(post, OTHER_ID);
		assertDeleted(hana, target);
		Saved before = saved();
		int linesBefore = logLines().size();

		for (long missing : new long[] { target, 0, -1, Long.MAX_VALUE }) {
			assertThat(delete(hana, missing).statusCode()).as("番号 %d", missing).isEqualTo(404);
		}
		assertThat(delete(ken, target).statusCode()).as("ほかの人が、消えたコメントを消す").isEqualTo(404);

		assertThat(saved()).isEqualTo(before);
		assertThat(eventLines(linesBefore, "comment_deleted")).isEmpty();
		assertThat(eventLines(linesBefore, "comment_delete_refused")).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1.5", "1%20or%201=1", "9223372036854775808" })
	void 番号が数字でない時や桁あふれの時は断る(String id) throws Exception {
		long post = createdId(hana);
		insertComment(post, ID);
		assertDeleted(hana, insertComment(post, ID));
		Saved before = saved();

		assertThat(delete(COMMENTS + id, bearer(hana)).statusCode()).isEqualTo(400);

		assertThat(saved()).isEqualTo(before);
	}

	// ---- ログインしていない人 ----

	@Test
	void ログインしていない人や使えないtokenでは消せない() throws Exception {
		long post = createdId(hana);
		long target = insertComment(post, ID);
		assertDeleted(hana, insertComment(post, ID));
		Saved before = saved();

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			String[] headers = entry.getValue();
			assertUnauthorized(entry.getKey(), delete(COMMENTS + target, headers));
			// コメントが無くても、番号が間違っていても、先にログインを確かめる
			assertUnauthorized(entry.getKey(), delete(COMMENTS + Long.MAX_VALUE, headers));
			assertUnauthorized(entry.getKey(), delete(COMMENTS + "abc", headers));
		}
		assertThat(saved()).isEqualTo(before);
	}

	// ---- 外のサイト ----

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからは書いた本人でも消せない(String header, String value) throws Exception {
		long post = createdId(hana);
		long target = insertComment(post, ID);
		// このアプリの画面からなら消せる
		assertThat(delete(COMMENTS + insertComment(post, ID), "Authorization", "Bearer " + hana, "Origin",
				"http://127.0.0.1:5173", "Sec-Fetch-Site", "same-origin").statusCode()).isEqualTo(204);
		Saved before = saved();

		HttpResponse<String> response = delete(COMMENTS + target, "Authorization", "Bearer " + hana, header, value);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(saved()).isEqualTo(before);
	}

	// ---- 途中の失敗 ----

	/** すぐに失敗する時と、確定（commit）の時に失敗する時。後の方は、確定の前に「消した」と記録する間違いを見つける。 */
	@ParameterizedTest
	@ValueSource(strings = {
			"create trigger test_refuse_delete before delete on comments for each row execute function test_refuse_delete()",
			"create constraint trigger test_refuse_delete after delete on comments deferrable initially deferred"
					+ " for each row execute function test_refuse_delete()" })
	void DBで失敗したら500だけを返しコメントは残り中身を出さない(String trigger, CapturedOutput output) throws Exception {
		String body = "himitsukomento";
		long post = createdId(hana);
		long target = insertComment(post, ID, body);
		insertComment(post, ID);
		Saved before = saved();
		int linesBefore = logLines().size();
		HttpResponse<String> response;
		try {
			// 例外の文に、コメントの本文が入るようにする
			db.sql("""
					create function test_refuse_delete() returns trigger language plpgsql as
					$$ begin raise exception 'himitsureigai %', old.body; end $$
					""").update();
			db.sql(trigger).update();
			response = delete(hana, target);
		}
		finally {
			// トリガーも一緒に外れる
			db.sql("drop function if exists test_refuse_delete() cascade").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertThat(response.body()).doesNotContain(body, "himitsureigai", "Exception", "test_refuse_delete");
		assertThat(saved()).isEqualTo(before);
		assertThat(eventLines(linesBefore, "comment_deleted")).isEmpty();
		assertNotLogged(output, linesBefore, body, "himitsureigai", hana);
		// 失敗の元が無くなれば、同じコメントを消せる
		assertDeleted(hana, target);
	}

	// ---- ログ ----

	@Test
	void 本文と名前とtokenをログに残さず窓口は型で残す(CapturedOutput output) throws Exception {
		String body = "himitsukomento";
		String hanaName = "himitsuhana";
		String kenName = "himitsuken";
		rename(ID, hanaName);
		rename(OTHER_ID, kenName);
		long target = insertComment(createdId(hana), ID, body);
		int linesBefore = logLines().size();

		HttpResponse<String> refused = delete(ken, target);
		assertThat(refused.statusCode()).isEqualTo(403);
		assertThat(refused.body()).doesNotContain(body, hanaName, kenName);
		assertThat(delete(hana, target).statusCode()).isEqualTo(204);
		assertThat(delete(hana, target).statusCode()).isEqualTo(404);
		assertThat(delete(COMMENTS + "abc", bearer(hana)).statusCode()).isEqualTo(400);
		assertThat(delete(COMMENTS + target).statusCode()).isEqualTo(401);

		// 401 は、窓口に入る前に断るので、窓口の型は見ない
		List<JsonNode> lines = requestLines(linesBefore);
		assertThat(lines).extracting(line -> line.get("status").asInt()).containsExactly(403, 204, 404, 400, 401);
		assertThat(lines.subList(0, 4)).extracting(line -> line.get("route").asString())
			.containsOnly("/api/comments/{id}");
		assertNotLogged(output, linesBefore, body, hanaName, kenName, hana, ken);
	}

	// ---- 投稿を消す ----

	@Test
	void 投稿を消すとその投稿のコメントはだれの物でも消えほかの投稿のコメントは残る() throws Exception {
		long target = createdId(hana);
		long another = createdId(hana);
		for (long post : new long[] { target, another }) {
			insertComment(post, ID);
			insertComment(post, OTHER_ID);
		}
		List<String> others = db.sql("select c::text from comments c where post_id = ? order by id")
			.param(another)
			.query(String.class)
			.list();
		assertThat(others).hasSize(2);

		assertThat(delete(POSTS + "/" + target, bearer(hana)).statusCode()).isEqualTo(204);

		assertThat(saved().comments()).isEqualTo(others);
	}

	// ---- API を呼ぶ ----

	private long createdId(String token) throws Exception {
		return createdPost(token, DISH, BODY).get("id").asLong();
	}

	private HttpResponse<String> delete(String token, long id) throws Exception {
		return delete(COMMENTS + id, bearer(token));
	}

	private HttpResponse<String> delete(String path, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(path)).DELETE(), headers);
	}

	/** 住所の番号のほかに、別のコメントの番号と持ち主を、place の場所に混ぜて送る。 */
	private HttpResponse<String> deleteWith(String place, String token, long id, long otherComment, long owner)
			throws Exception {
		String values = "id=" + otherComment + "&commentId=" + otherComment + "&userId=" + owner;
		if (place.equals("住所")) {
			return delete(COMMENTS + id + "?" + values, bearer(token));
		}
		boolean json = place.equals("JSON");
		String body = json
				? JSON.writeValueAsString(Map.of("id", otherComment, "commentId", otherComment, "userId", owner)) : values;
		return send(HttpRequest.newBuilder(uri(COMMENTS + id))
			.header("Content-Type", json ? "application/json" : "application/x-www-form-urlencoded")
			.method("DELETE", BodyPublishers.ofString(body)), bearer(token));
	}

	// ---- 結果を確かめる ----

	/** 204 で本文は空。行が消え、だれがどのコメントを消したかを 1 行だけ残す。 */
	private void assertDeleted(String token, long commentId) throws Exception {
		int linesBefore = logLines().size();

		HttpResponse<String> response = delete(token, commentId);

		assertThat(response.statusCode()).isEqualTo(204);
		assertThat(response.body()).isEmpty();
		assertThat(db.sql("select count(*) from comments where id = ?").param(commentId).query(Integer.class).single())
			.isZero();
		assertEventLine(linesBefore, "comment_deleted", "INFO", userIdOf(token), commentId);
		assertThat(eventLines(linesBefore, "comment_delete_refused")).isEmpty();
	}

	/** 403 で断り、何も変えず、返事に中身を出さず、だれがどのコメントを消そうとしたかを 1 行だけ残す。 */
	private void assertDeleteRefused(String token, long commentId) throws Exception {
		Saved before = saved();
		int linesBefore = logLines().size();

		HttpResponse<String> response = delete(token, commentId);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(response.body()).doesNotContain(COMMENT, NAME, OTHER_NAME, "Exception");
		assertThat(saved()).isEqualTo(before);
		assertEventLine(linesBefore, "comment_delete_refused", "WARN", userIdOf(token), commentId);
		assertThat(eventLines(linesBefore, "comment_deleted")).isEmpty();
	}

	private void assertEventLine(int linesBefore, String event, String level, long userId, long commentId)
			throws IOException {
		assertThat(eventLines(linesBefore, event)).as(event).singleElement().satisfies(line -> {
			assertThat(line.get("level").asString()).isEqualTo(level);
			assertThat(line.get("userId").asLong()).isEqualTo(userId);
			assertThat(line.get("commentId").asLong()).isEqualTo(commentId);
		});
	}

	private long userIdOf(String token) {
		return userId(token.equals(hana) ? ID : OTHER_ID);
	}

	// ---- DB とフォルダーを見る・変える ----

	private long insertComment(long postId, String loginId) {
		return insertComment(postId, loginId, COMMENT);
	}

	private long insertComment(long postId, String loginId, String body) {
		return db.sql("insert into comments (post_id, user_id, body) values (?, ?, ?) returning id")
			.params(postId, userId(loginId), body)
			.query(Long.class)
			.single();
	}

	/** コメントの番号を決めて入れる。自動の番号とぶつからないように、同じテストで上の 2 つと混ぜない。 */
	private long insertComment(long id, long postId, String loginId) {
		return db.sql("""
				insert into comments (id, post_id, user_id, body) overriding system value
				values (?, ?, ?, ?) returning id
				""").params(id, postId, userId(loginId), COMMENT).query(Long.class).single();
	}

	private void insertStamp(long postId, String loginId) {
		db.sql("insert into stamps (post_id, user_id, kind) values (?, ?, 'like')")
			.params(postId, userId(loginId))
			.update();
	}

	/** コメント・投稿・スタンプ・写真の行と、写真のファイルの、ある時の姿。前後で丸ごと比べる。 */
	private record Saved(List<String> comments, List<String> posts, List<String> stamps, List<String> images,
			Map<Path, Integer> files) {
	}

	private Saved saved() throws IOException {
		// 0 番のコメントは無いので、全部になる
		return savedExcept(0);
	}

	/** target のコメントの行だけを除いた姿。消した後にあるべき姿なので、消す前に読む。 */
	private Saved savedExcept(long target) throws IOException {
		Map<Path, Integer> files = new LinkedHashMap<>();
		for (Path file : savedFiles()) {
			files.put(file, Arrays.hashCode(Files.readAllBytes(file)));
		}
		return new Saved(
				db.sql("select c::text from comments c where id <> ? order by id")
					.param(target)
					.query(String.class)
					.list(),
				db.sql("select p::text from posts p order by id").query(String.class).list(),
				db.sql("select s::text from stamps s order by s::text").query(String.class).list(),
				db.sql("select i::text from post_images i order by id").query(String.class).list(), files);
	}

}
