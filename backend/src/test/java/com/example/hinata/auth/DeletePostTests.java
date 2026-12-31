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

/** 投稿を消す（DELETE /api/posts/{id}）。行と写真のファイルが一緒に消え、ほかの投稿を巻き込まないことを確かめる。 */
class DeletePostTests extends PostApiTestSupport {

	private static final String JSON_TYPE = "application/json";

	private static final String FORM_TYPE = "application/x-www-form-urlencoded";

	// ---- 消す ----

	@Test
	void 真ん中の投稿を消すと行と4枚の写真が全部消えほかの投稿は何も変わらない() throws Exception {
		// 中身も日時も同じにして、番号のほかの物で行を選ぶ間違いも見つける
		JsonNode first = createdPost(hana, DISH, BODY, PHOTO, PHOTO);
		createdPost(ken, DISH, BODY, PHOTO, PHOTO);
		JsonNode middle = createdPost(hana, DISH, BODY, PHOTO, PHOTO, PHOTO, PHOTO);
		createdPost(ken, DISH, BODY, PHOTO, PHOTO);
		JsonNode last = createdPost(hana, DISH, BODY, PHOTO, PHOTO);
		db.sql("update posts set created_at = now() - interval '1 day'").update();
		long target = middle.get("id").asLong();
		assertThat(savedFiles()).hasSize(12);
		Saved others = savedExcept(target);
		assertThat(others.files()).hasSize(8);
		List<Long> order = idsOf(postsOf(page(ken, ""))).stream().filter(id -> id != target).toList();

		assertDeleted(hana, target);

		assertThat(saved()).isEqualTo(others);
		assertGone(target, imageIdsOf(middle));
		assertThat(idsOf(postsOf(page(ken, "")))).isEqualTo(order).hasSize(4);
		assertThat(idsOf(postsOf(authorPage(ID)))).containsExactly(last.get("id").asLong(), first.get("id").asLong());
		for (JsonNode post : List.of(first, last)) {
			for (long image : imageIdsOf(post)) {
				assertThat(getImage(image, ken).statusCode()).isEqualTo(200);
			}
		}
	}

	@Test
	void 写真の無い昔の投稿も消せる() throws Exception {
		createdPost(hana, DISH, BODY);
		long target = insertPosts(3).get(1);
		Saved others = savedExcept(target);

		assertDeleted(hana, target);

		assertThat(saved()).isEqualTo(others);
		assertGone(target, List.of());
	}

	// ---- 他人の投稿 ----

	@Test
	void 他人の投稿はどれも消せず写真も残り断ったことがログに残る() throws Exception {
		List<Long> hanaPosts = List.of(createdId(hana), createdId(hana), createdId(hana));
		List<Long> kenPosts = List.of(createdId(ken), createdId(ken));
		// 2 人とも、自分の投稿なら消せる
		assertDeleted(hana, hanaPosts.get(1));
		assertDeleted(ken, kenPosts.get(0));

		assertDeleteRefused(ken, hanaPosts.get(0));
		assertDeleteRefused(ken, hanaPosts.get(2));
		assertDeleteRefused(hana, kenPosts.get(1));
	}

	@Test
	void 同じ名前の別の人の投稿も消せない() throws Exception {
		rename(OTHER_ID, NAME);
		long hanaPost = createdId(hana);
		long kenPost = createdId(ken);
		Saved others = savedExcept(kenPost);

		assertDeleteRefused(ken, hanaPost);
		assertDeleteRefused(hana, kenPost);
		assertDeleted(ken, kenPost);

		assertThat(saved()).isEqualTo(others);
	}

	/** 付け足した値は、無視しても（204・403・404）、断っても（400・415）よい。 */
	@ParameterizedTest
	@ValueSource(strings = { "住所", "JSON", "フォーム" })
	void 別の番号や持ち主を混ぜて送っても対象も持ち主も変わらない(String place) throws Exception {
		assertDeleted(hana, createdId(hana));
		long target = createdId(hana);
		long another = createdId(hana);
		long kenPost = createdId(ken);
		Saved before = saved();
		Saved others = savedExcept(target);

		// 他人の投稿に、持ち主のふりをする値や、自分の投稿の番号を付ける
		assertThat(deleteWith(place, ken, target, kenPost, userId(ID)).statusCode()).isIn(400, 403, 415);
		assertThat(saved()).isEqualTo(before);
		// 無い投稿に、自分の投稿の番号を付ける
		assertThat(deleteWith(place, hana, Long.MAX_VALUE, another, userId(ID)).statusCode()).isIn(400, 404, 415);
		assertThat(saved()).isEqualTo(before);

		// 自分の投稿に、別の投稿の番号と別の人を付ける
		int status = deleteWith(place, hana, target, another, userId(OTHER_ID)).statusCode();

		assertThat(status).isIn(204, 400, 415);
		assertThat(saved()).isEqualTo((status == 204) ? others : before);
	}

	// ---- 無い投稿 ----

	@Test
	void 無い番号やもう消した投稿は404になりほかの投稿は変わらない() throws Exception {
		createdPost(hana, DISH, BODY);
		long target = createdId(hana);
		createdPost(hana, DISH, BODY);
		assertDeleted(hana, target);
		Saved before = saved();
		int linesBefore = logLines().size();

		for (long missing : new long[] { target, 0, -1, Long.MAX_VALUE }) {
			assertThat(delete(hana, missing).statusCode()).as("番号 %d", missing).isEqualTo(404);
		}
		assertThat(delete(ken, target).statusCode()).as("ほかの人が、消えた投稿を消す").isEqualTo(404);

		assertThat(saved()).isEqualTo(before);
		assertThat(eventLines(linesBefore, "post_deleted")).isEmpty();
		assertThat(eventLines(linesBefore, "post_delete_refused")).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1.5", "1%20or%201=1", "9223372036854775808" })
	void 番号が数字でない時や桁あふれの時は断る(String id) throws Exception {
		createdPost(hana, DISH, BODY);
		assertDeleted(hana, createdId(hana));
		Saved before = saved();

		assertThat(delete(POSTS + "/" + id, bearer(hana)).statusCode()).isEqualTo(400);

		assertThat(saved()).isEqualTo(before);
	}

	// ---- ログインしていない人 ----

	@Test
	void E8_ログインしていない人や使えないtokenでは消せない() throws Exception {
		long target = createdId(hana);
		assertDeleted(hana, createdId(hana));
		Saved before = saved();

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			String[] headers = entry.getValue();
			assertUnauthorized(entry.getKey(), delete(pathOf(target), headers));
			// 投稿が無くても、番号が間違っていても、先にログインを確かめる
			assertUnauthorized(entry.getKey(), delete(pathOf(Long.MAX_VALUE), headers));
			assertUnauthorized(entry.getKey(), delete(POSTS + "/abc", headers));
		}
		assertThat(saved()).isEqualTo(before);
	}

	// ---- 外のサイト ----

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからはログインした本人でも消せない(String header, String value) throws Exception {
		long target = createdId(hana);
		// このアプリの画面からなら消せる
		assertThat(delete(pathOf(createdId(hana)), "Authorization", "Bearer " + hana, "Origin", "http://127.0.0.1:5173",
				"Sec-Fetch-Site", "same-origin").statusCode()).isEqualTo(204);
		Saved before = saved();

		HttpResponse<String> response = delete(pathOf(target), "Authorization", "Bearer " + hana, header, value);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(saved()).isEqualTo(before);
	}

	// ---- 途中の失敗 ----

	/** すぐに失敗する時と、確定（commit）の時に失敗する時。後の方は、確定の前にファイルを消す間違いを見つける。 */
	@ParameterizedTest
	@ValueSource(strings = {
			"create trigger test_refuse_delete before delete on posts for each row execute function test_refuse_delete()",
			"create constraint trigger test_refuse_delete after delete on posts deferrable initially deferred"
					+ " for each row execute function test_refuse_delete()" })
	void DBで失敗したら500だけを返し行もファイルも全部残る(String trigger, CapturedOutput output) throws Exception {
		String dish = "himitsuryori";
		String body = "himitsukansou";
		assertDeleted(hana, createdId(hana));
		long target = createdPost(hana, dish, body, PHOTO, PHOTO).get("id").asLong();
		createdPost(hana, DISH, BODY);
		Saved before = saved();
		int linesBefore = logLines().size();
		HttpResponse<String> response;
		try {
			// 例外の文に、投稿の中身が入るようにする
			db.sql("""
					create function test_refuse_delete() returns trigger language plpgsql as
					$$ begin raise exception 'himitsureigai % %', old.dish_name, old.body; end $$
					""").update();
			db.sql(trigger).update();
			response = delete(hana, target);
		}
		finally {
			// トリガーも一緒に外れる
			db.sql("drop function if exists test_refuse_delete() cascade").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertThat(response.body()).doesNotContain(dish, body, "himitsureigai", "Exception", "test_refuse_delete");
		assertThat(saved()).isEqualTo(before);
		assertThat(eventLines(linesBefore, "failure")).hasSize(1);
		assertThat(eventLines(linesBefore, "post_deleted")).isEmpty();
		assertThat(eventLines(linesBefore, "photo_delete_failed")).isEmpty();
		assertNotLogged(output, linesBefore, dish, body, "himitsureigai", hana);
		// 失敗の元が無くなれば、同じ投稿を消せる
		assertDeleted(hana, target);
	}

	@Test
	void ファイルを消せなくても投稿は消えほかの写真も消え消せなかった分だけログに残る(CapturedOutput output) throws Exception {
		createdPost(hana, DISH, BODY, PHOTO, PHOTO);
		JsonNode created = createdPost(hana, DISH, BODY, PHOTO, PHOTO, PHOTO, PHOTO);
		long target = created.get("id").asLong();
		List<Path> photos = photosOf(target);
		assertThat(photos).hasSize(4);
		// 1 枚目と 3 枚目を、中身のある同じ名前のフォルダーに替えて、消せないようにする
		List<Path> stuck = List.of(photos.get(0), photos.get(2));
		try {
			for (Path photo : stuck) {
				Files.delete(photo);
				Files.createDirectory(photo);
				Files.writeString(photo.resolve("inside.txt"), "x");
			}
			// フォルダーの中のファイルは、残る方に入る
			Saved others = savedExcept(target);
			int linesBefore = logLines().size();

			HttpResponse<String> response = delete(hana, target);

			assertThat(response.statusCode()).isEqualTo(204);
			assertThat(response.body()).isEmpty();
			assertThat(saved()).isEqualTo(others);
			assertDeletedLine(linesBefore, userId(ID), target);
			assertThat(eventLines(linesBefore, "photo_delete_failed")).hasSize(2).allSatisfy(line -> {
				assertThat(line.get("level").asString()).isEqualTo("WARN");
				assertThat(line.get("postId").asLong()).isEqualTo(target);
			});
			assertThat(eventLines(linesBefore, "failure")).isEmpty();
			assertNotLogged(output, linesBefore, PHOTO_AREA.getFileName().toString());
			assertGone(target, imageIdsOf(created));
		}
		finally {
			for (Path photo : stuck) {
				Files.deleteIfExists(photo.resolve("inside.txt"));
				Files.deleteIfExists(photo);
			}
		}
	}

	@Test
	void ファイルが先に無くなっていても残りの写真と投稿を消せる() throws Exception {
		createdPost(hana, DISH, BODY);
		long target = createdPost(hana, DISH, BODY, PHOTO, PHOTO, PHOTO).get("id").asLong();
		Files.delete(photosOf(target).getFirst());
		Saved others = savedExcept(target);

		// 消せなかった記録が出ないことも、この中で確かめる
		assertDeleted(hana, target);

		assertThat(saved()).isEqualTo(others);
	}

	// ---- ログ ----

	@Test
	void 料理名と感想と名前とtokenをログに残さず窓口は型で残す(CapturedOutput output) throws Exception {
		String dish = "himitsuryori";
		String body = "himitsukansou";
		String name = "himitsunamae";
		rename(ID, name);
		long target = createdPost(hana, dish, body).get("id").asLong();
		int linesBefore = logLines().size();

		assertThat(delete(ken, target).statusCode()).isEqualTo(403);
		assertThat(delete(hana, target).statusCode()).isEqualTo(204);
		assertThat(delete(hana, target).statusCode()).isEqualTo(404);
		assertThat(delete(POSTS + "/abc", bearer(hana)).statusCode()).isEqualTo(400);
		assertThat(delete(pathOf(target)).statusCode()).isEqualTo(401);

		// 401 は、窓口に入る前に断るので、窓口の型は見ない
		List<JsonNode> lines = requestLines(linesBefore);
		assertThat(lines).extracting(line -> line.get("status").asInt()).containsExactly(403, 204, 404, 400, 401);
		assertThat(lines).extracting(line -> line.get("method").asString()).containsOnly("DELETE");
		assertThat(lines.subList(0, 4)).extracting(line -> line.get("route").asString()).containsOnly("/api/posts/{id}");
		assertNotLogged(output, linesBefore, dish, body, name, hana, ken);
	}

	// ---- API を呼ぶ ----

	private static String pathOf(long id) {
		return POSTS + "/" + id;
	}

	private long createdId(String token) throws Exception {
		return createdPost(token, DISH, BODY).get("id").asLong();
	}

	private HttpResponse<String> delete(String token, long id) throws Exception {
		return delete(pathOf(id), bearer(token));
	}

	private HttpResponse<String> delete(String path, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(path)).DELETE(), headers);
	}

	/** 住所の番号のほかに、別の投稿の番号と持ち主を、place の場所に混ぜて送る。 */
	private HttpResponse<String> deleteWith(String place, String token, long id, long otherPost, long owner)
			throws Exception {
		String values = "id=" + otherPost + "&postId=" + otherPost + "&userId=" + owner;
		if (place.equals("住所")) {
			return delete(pathOf(id) + "?" + values, bearer(token));
		}
		boolean json = place.equals("JSON");
		String body = json ? JSON.writeValueAsString(Map.of("id", otherPost, "postId", otherPost, "userId", owner)) : values;
		return send(HttpRequest.newBuilder(uri(pathOf(id)))
			.header("Content-Type", json ? JSON_TYPE : FORM_TYPE)
			.method("DELETE", BodyPublishers.ofString(body)), bearer(token));
	}

	private JsonNode authorPage(String loginId) throws Exception {
		HttpResponse<String> response = get("/api/users/" + userId(loginId) + "/posts", bearer(ken));
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	// ---- 結果を確かめる ----

	/** 204 で本文は空。だれがどの投稿を消したかを 1 行だけ残す。 */
	private void assertDeleted(String token, long postId) throws Exception {
		int linesBefore = logLines().size();

		HttpResponse<String> response = delete(token, postId);

		assertThat(response.statusCode()).isEqualTo(204);
		assertThat(response.body()).isEmpty();
		assertDeletedLine(linesBefore, userIdOf(token), postId);
		assertThat(eventLines(linesBefore, "photo_delete_failed")).isEmpty();
	}

	private void assertDeletedLine(int linesBefore, long userId, long postId) throws IOException {
		assertEventLine(linesBefore, "post_deleted", "INFO", userId, postId);
		assertThat(eventLines(linesBefore, "post_delete_refused")).isEmpty();
	}

	/** 403 で断り、何も変えず、返事に中身を出さず、だれがどの投稿を消そうとしたかを 1 行だけ残す。 */
	private void assertDeleteRefused(String token, long postId) throws Exception {
		Saved before = saved();
		int linesBefore = logLines().size();

		HttpResponse<String> response = delete(token, postId);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(response.body()).doesNotContain(DISH, BODY, NAME, OTHER_NAME, "Exception");
		assertThat(saved()).isEqualTo(before);
		assertEventLine(linesBefore, "post_delete_refused", "WARN", userIdOf(token), postId);
		assertThat(eventLines(linesBefore, "post_deleted")).isEmpty();
	}

	private void assertEventLine(int linesBefore, String event, String level, long userId, long postId)
			throws IOException {
		assertThat(eventLines(linesBefore, event)).as(event).singleElement().satisfies(line -> {
			assertThat(line.get("level").asString()).isEqualTo(level);
			assertThat(line.get("userId").asLong()).isEqualTo(userId);
			assertThat(line.get("postId").asLong()).isEqualTo(postId);
		});
	}

	/** どちらの一覧にも出ず、写真も見られず、直すこともできない。 */
	private void assertGone(long postId, List<Long> imageIds) throws Exception {
		assertThat(idsOf(postsOf(page(hana, "")))).doesNotContain(postId);
		assertThat(idsOf(postsOf(authorPage(ID)))).doesNotContain(postId);
		for (long image : imageIds) {
			assertThat(getImage(image, hana).statusCode()).as("写真 %d", image).isEqualTo(404);
		}
		String json = JSON.writeValueAsString(Map.of("dishName", DISH, "body", BODY));
		assertThat(send(HttpRequest.newBuilder(uri(pathOf(postId)))
			.header("Content-Type", JSON_TYPE)
			.PUT(BodyPublishers.ofString(json)), bearer(hana)).statusCode()).isEqualTo(404);
	}

	private long userIdOf(String token) {
		return userId(token.equals(hana) ? ID : OTHER_ID);
	}

	// ---- DB とフォルダーを見る ----

	/** 投稿の行・写真の行・写真のファイルの、ある時の姿。前後で丸ごと比べる。 */
	private record Saved(List<String> posts, List<String> images, Map<Path, Integer> files) {
	}

	private Saved saved() throws IOException {
		// 0 番の投稿は無いので、全部になる
		return savedExcept(0);
	}

	/** target の投稿の行・写真の行・写真のファイルを除いた姿。消した後にあるべき姿なので、消す前に読む。 */
	private Saved savedExcept(long target) throws IOException {
		List<Path> excluded = photosOf(target);
		Map<Path, Integer> files = new LinkedHashMap<>();
		for (Path file : savedFiles()) {
			if (!excluded.contains(file)) {
				files.put(file, Arrays.hashCode(Files.readAllBytes(file)));
			}
		}
		return new Saved(
				db.sql("select p::text from posts p where id <> ? order by id").param(target).query(String.class).list(),
				db.sql("select i::text from post_images i where post_id <> ? order by id")
					.param(target)
					.query(String.class)
					.list(),
				files);
	}

	/** その投稿の写真のファイルの場所を、並び順に返す。 */
	private List<Path> photosOf(long postId) {
		return db.sql("select path from post_images where post_id = ? order by position")
			.param(postId)
			.query(String.class)
			.list()
			.stream()
			.map(PHOTO_DIR::resolve)
			.toList();
	}

}
