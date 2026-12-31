package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** 投稿を直す（PUT /api/posts/{id}）受け入れ条件 E2・E3・E4・E5・E8 の、API の分。ほかの投稿を巻き込まないことも確かめる。 */
class EditPostTests extends PostApiTestSupport {

	private static final String NEW_DISH = "かぼちゃのスープ";

	private static final String NEW_BODY = "牛乳でのばしました";

	private static final String JSON_TYPE = "application/json";

	/** 絵文字 1 つ。code point では 1 文字、Java の length() では 2 文字。 */
	private static final String EMOJI = "\uD83C\uDF5B";

	// ---- E2 直す ----

	@Test
	void E2_直すとその投稿の料理名と感想だけが変わりほかの投稿も写真も並び順も変わらない() throws Exception {
		// どの投稿も同じ中身にして、番号のほかの物で行を選ぶ間違いも見つける。直すのは真ん中の投稿
		createdPost(hana, DISH, BODY);
		createdPost(ken, DISH, BODY);
		JsonNode created = createdPost(hana, DISH, BODY, PHOTO, PHOTO);
		long target = created.get("id").asLong();
		createdPost(ken, DISH, BODY);
		createdPost(hana, DISH, BODY);
		// 投稿した日時と直した日時を、見分けられるようにする
		db.sql("update posts set created_at = now() - interval '3 days' where id = ?").param(target).update();
		assertThat(db.sql("select count(*) from posts where updated_at is not null").query(Integer.class).single())
			.as("直す前の updated_at")
			.isZero();
		Saved others = savedExcept(target);
		String fixed = ownerAndCreatedAt(target);
		List<Long> order = idsOf(postsOf(page(ken, "")));

		JsonNode edited = edited(edit(hana, target, NEW_DISH, NEW_BODY));

		assertPost(edited, NAME, NEW_DISH, NEW_BODY, true);
		assertThat(edited.get("id").asLong()).isEqualTo(target);
		assertThat(imageIdsOf(edited)).isEqualTo(imageIdsOf(created)).hasSize(2);
		assertThat(createdAtOf(edited)).isCloseTo(time("created_at", target), within(1, ChronoUnit.MILLIS));
		assertContent(target, NEW_DISH, NEW_BODY);
		assertThat(time("updated_at", target)).isCloseTo(Instant.now(), within(2, ChronoUnit.MINUTES));
		assertThat(ownerAndCreatedAt(target)).isEqualTo(fixed);
		assertThat(savedExcept(target)).isEqualTo(others);
		// ほかの人の一覧でも、同じ場所に直した後の中身が出る
		List<JsonNode> seenByKen = postsOf(page(ken, ""));
		assertThat(idsOf(seenByKen)).isEqualTo(order);
		assertPost(seenByKen.get(2), NAME, NEW_DISH, NEW_BODY, false);
	}

	@Test
	void もう一度直すとupdated_atも新しくなる() throws Exception {
		long target = insertPosts(1).getFirst();
		db.sql("update posts set updated_at = now() - interval '1 day' where id = ?").param(target).update();

		edited(edit(hana, target, NEW_DISH, NEW_BODY));

		assertThat(time("updated_at", target)).isCloseTo(Instant.now(), within(2, ChronoUnit.MINUTES));
	}

	@Test
	void 同じ内容で2回送っても2回とも成功し結果は同じ() throws Exception {
		long target = insertPosts(3).get(1);
		Saved others = savedExcept(target);

		JsonNode first = edited(edit(hana, target, NEW_DISH, NEW_BODY));
		JsonNode second = edited(edit(hana, target, NEW_DISH, NEW_BODY));

		assertThat(second).isEqualTo(first);
		assertContent(target, NEW_DISH, NEW_BODY);
		assertThat(savedExcept(target)).isEqualTo(others);
	}

	// ---- E3 入力の決まり ----

	@Test
	void 前後の空白を除き改行はLFにそろえ記号はそのまま残す() throws Exception {
		long target = insertPosts(1).getFirst();
		String dish = "<b>\"煮物\"</b>\u3000& '; --";
		String body = "一行目\n\n三行目\tタブの後 #{y} ${x} \\n %s";

		JsonNode edited = edited(edit(hana, target, " \u3000" + dish + "\u3000 ", "\u3000 " + body.replace("\n", "\r\n") + " \u3000"));

		assertPost(edited, NAME, dish, body, true);
		assertContent(target, dish, body);
	}

	@Test
	void E3_上限ちょうどまで直せて絵文字もCRLFも1文字と数える() throws Exception {
		long target = insertPosts(1).getFirst();

		for (String letter : List.of("あ", EMOJI)) {
			// 空白は、除いてから数える
			edited(edit(hana, target, "\u3000" + letter.repeat(50) + " ", " " + letter.repeat(500) + "\u3000"));
			assertContent(target, letter.repeat(50), letter.repeat(500));
		}
		// LF にそろえると 500 文字ちょうど
		edited(edit(hana, target, "あ", "あ\r\n".repeat(249) + "あい"));
		assertContent(target, "あ", "あ\n".repeat(249) + "あい");
	}

	@Test
	void E3_上限を1文字でも超えたら断る() throws Exception {
		long target = insertPosts(1).getFirst();

		for (String letter : List.of("あ", EMOJI)) {
			assertInputRefused(target, letter.repeat(51), NEW_BODY, "dishName");
			assertInputRefused(target, NEW_DISH, letter.repeat(501), "body");
		}
		assertInputRefused(target, "あ".repeat(51), "あ".repeat(501), "body,dishName");
	}

	/** 最後の 2 つは、幅の無い空白と、右から左へ書く印（どちらも目に見えない）。 */
	@ParameterizedTest
	@ValueSource(strings = { "", " \u3000 ", "\u200B", "\u202E" })
	void E3_空や空白だけや見えない文字だけなら断る(String blank) throws Exception {
		long target = insertPosts(1).getFirst();

		assertInputRefused(target, blank, NEW_BODY, "dishName");
		assertInputRefused(target, NEW_DISH, blank, "body");
	}

	@Test
	void E3_使えない制御文字が途中にあれば断る() throws Exception {
		long target = insertPosts(1).getFirst();

		// NUL・タブ・LF・CR・DEL
		for (int codePoint : new int[] { 0x00, 0x09, 0x0A, 0x0D, 0x7F }) {
			assertInputRefused(target, "かぼちゃ" + Character.toString(codePoint) + "煮物", NEW_BODY, "dishName");
		}
		// NUL・LF が続かない CR・ESC
		for (int codePoint : new int[] { 0x00, 0x0D, 0x1B }) {
			assertInputRefused(target, NEW_DISH, "甘く" + Character.toString(codePoint) + "できた", "body");
		}
	}

	@Test
	void E3_欄が無い時や文字でない時やJSONとして読めない時は断る() throws Exception {
		long target = insertPosts(1).getFirst();
		Saved before = saved();

		for (String json : List.of("{}", "{\"dishName\":\"煮物\"}", "{\"body\":\"感想\"}",
				"{\"dishName\":null,\"body\":\"感想\"}", "{\"dishName\":\"煮物\",\"body\":null}",
				"{\"dishName\":123,\"body\":\"感想\"}", "{\"dishName\":\"煮物\",\"body\":true}",
				"{\"dishName\":\"煮物\",\"body\":\"感想\"", "")) {
			assertThat(put(pathOf(target), JSON_TYPE, json, bearer(hana)).statusCode()).as(json).isEqualTo(400);
		}
		// JSON でない形。415 は「その形は受け取らない」の番号
		String form = new String(form("煮物", "感想").finished(), StandardCharsets.UTF_8);
		assertThat(put(pathOf(target), Form.CONTENT_TYPE, form, bearer(hana)).statusCode()).isIn(400, 415);
		assertThat(put(pathOf(target), "application/x-www-form-urlencoded", "dishName=a&body=b", bearer(hana)).statusCode())
			.isIn(400, 415);
		assertThat(put(pathOf(target), "text/plain", json(NEW_DISH, NEW_BODY), bearer(hana)).statusCode()).isIn(400, 415);
		assertThat(saved()).isEqualTo(before);
	}

	// ---- E4 他人の投稿 ----

	@Test
	void E4_他人の投稿はどれも直せず断ったことがログに残る() throws Exception {
		List<Long> hanaPosts = insertPosts(3);
		long kenPost = createdPost(ken, "けんの料理", "けんの感想").get("id").asLong();
		// 2 人とも、自分の投稿なら直せる
		edited(edit(ken, kenPost, "けんの新しい料理", "けんの新しい感想"));
		edited(edit(hana, hanaPosts.get(0), "はなの新しい料理", "はなの新しい感想"));
		Saved before = saved();

		for (long post : hanaPosts) {
			assertEditRefused(ken, userId(OTHER_ID), post);
		}
		assertEditRefused(hana, userId(ID), kenPost);

		assertThat(saved()).isEqualTo(before);
	}

	@Test
	void E4_同じ名前の別の人の投稿も直せない() throws Exception {
		rename(OTHER_ID, NAME);
		long hanaPost = createdPost(hana, DISH, BODY).get("id").asLong();
		long kenPost = createdPost(ken, DISH, BODY).get("id").asLong();
		Saved hanaBefore = savedExcept(kenPost);

		edited(edit(ken, kenPost, NEW_DISH, NEW_BODY));
		assertThat(edit(ken, hanaPost, NEW_DISH, NEW_BODY).statusCode()).isEqualTo(403);

		assertThat(savedExcept(kenPost)).isEqualTo(hanaBefore);
	}

	@Test
	void E4_番号や名前や日時を混ぜて送っても効かない() throws Exception {
		long target = createdPost(hana, DISH, BODY).get("id").asLong();
		long another = createdPost(hana, DISH, BODY).get("id").asLong();
		long kenPost = createdPost(ken, DISH, BODY).get("id").asLong();
		edited(edit(hana, target, NEW_DISH, NEW_BODY));
		String fixed = ownerAndCreatedAt(target);
		Saved others = savedExcept(target);

		// 自分の投稿に、別の投稿の番号・別の人・昔の日時を付ける。無視しても、断ってもよい
		Map<String, Object> extra = new HashMap<>(Map.of("dishName", "混ぜた料理", "body", "混ぜた感想", "id", another, "userId",
				userId(OTHER_ID), "authorId", userId(OTHER_ID), "authorName", OTHER_NAME, "createdAt",
				"2001-01-01T00:00:00Z", "updatedAt", "2001-01-01T00:00:00Z", "mine", false, "imageIds", List.of()));
		String query = "?id=" + another + "&userId=" + userId(OTHER_ID);
		HttpResponse<String> own = put(pathOf(target) + query, JSON_TYPE, JSON.writeValueAsString(extra), bearer(hana));

		assertThat(own.statusCode()).isIn(200, 400);
		if (own.statusCode() == 200) {
			assertPost(JSON.readTree(own.body()), NAME, "混ぜた料理", "混ぜた感想", true);
			assertContent(target, "混ぜた料理", "混ぜた感想");
		}
		else {
			assertContent(target, NEW_DISH, NEW_BODY);
		}
		assertThat(ownerAndCreatedAt(target)).isEqualTo(fixed);
		assertThat(time("updated_at", target)).isCloseTo(Instant.now(), within(2, ChronoUnit.MINUTES));
		assertThat(savedExcept(target)).isEqualTo(others);

		// 他人の投稿に、持ち主のふりをする値や、自分の投稿の番号を付ける
		Saved before = saved();
		extra.putAll(Map.of("id", kenPost, "userId", userId(ID), "authorId", userId(ID), "authorName", NAME, "mine", true));
		HttpResponse<String> notOwn = put(pathOf(target) + "?id=" + kenPost + "&userId=" + userId(ID), JSON_TYPE,
				JSON.writeValueAsString(extra), bearer(ken));

		assertThat(notOwn.statusCode()).isIn(400, 403);
		assertThat(saved()).isEqualTo(before);
	}

	// ---- E5 無い投稿 ----

	@Test
	void E5_無い番号や消えた投稿は404になりほかの投稿は変わらない() throws Exception {
		List<Long> ids = insertPosts(3);
		// 消す前は直せた投稿で確かめる（窓口が無い時の 404 と区別する）
		edited(edit(hana, ids.get(1), NEW_DISH, NEW_BODY));
		db.sql("delete from posts where id = ?").param(ids.get(1)).update();
		Saved before = saved();

		for (long missing : new long[] { ids.get(1), 0, -1, Long.MAX_VALUE }) {
			assertThat(edit(hana, missing, NEW_DISH, NEW_BODY).statusCode()).as("番号 %d", missing).isEqualTo(404);
		}
		assertThat(saved()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1.5", "1%20or%201=1", "9223372036854775808" })
	void E5_番号が数字でない時や桁あふれの時は断る(String id) throws Exception {
		insertPosts(2);
		Saved before = saved();

		assertThat(put(POSTS + "/" + id, JSON_TYPE, json(NEW_DISH, NEW_BODY), bearer(hana)).statusCode()).isEqualTo(400);
		assertThat(saved()).isEqualTo(before);
	}

	// ---- E8 ログインしていない人 ----

	@Test
	void E8_ログインしていない人や使えないtokenでは直せない() throws Exception {
		long target = insertPosts(1).getFirst();
		edited(edit(hana, target, NEW_DISH, NEW_BODY));
		Saved before = saved();

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			String[] headers = entry.getValue();
			assertUnauthorized(entry.getKey(), put(pathOf(target), JSON_TYPE, json(DISH, BODY), headers));
			// 入力が間違っていても、投稿が無くても、先にログインを確かめる
			assertUnauthorized(entry.getKey(), put(pathOf(target), JSON_TYPE, "{}", headers));
			assertUnauthorized(entry.getKey(), put(pathOf(Long.MAX_VALUE), JSON_TYPE, json(DISH, BODY), headers));
		}
		assertThat(saved()).isEqualTo(before);
	}

	// ---- 外のサイト ----

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからはログインした本人でも直せない(String header, String value) throws Exception {
		long target = insertPosts(1).getFirst();
		// このアプリの画面からなら直せる
		edited(put(pathOf(target), JSON_TYPE, json(NEW_DISH, NEW_BODY), "Authorization", "Bearer " + hana, "Origin",
				"http://127.0.0.1:5173", "Sec-Fetch-Site", "same-origin"));
		Saved before = saved();

		HttpResponse<String> response = put(pathOf(target), JSON_TYPE, json(DISH, BODY), "Authorization", "Bearer " + hana,
				header, value);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(saved()).isEqualTo(before);
	}

	// ---- ログと失敗 ----

	@Test
	void 直す前と後の中身と名前とtokenをログに残さない(CapturedOutput output) throws Exception {
		String oldDish = "himitsumaeryori";
		String oldBody = "himitsumaekansou";
		String dish = "himitsuatoryori";
		String body = "himitsuatokansou";
		String name = "himitsunamae";
		rename(ID, name);
		long target = createdPost(hana, oldDish, oldBody).get("id").asLong();
		int linesBefore = logLines().size();

		assertThat(edit(ken, target, dish, body).statusCode()).isEqualTo(403);
		assertPost(edited(edit(hana, target, dish, body)), name, dish, body, true);
		// 長すぎる・制御文字・引用符が無くて読めない JSON
		assertThat(edit(hana, target, dish.repeat(10), body.repeat(50)).statusCode()).isEqualTo(400);
		assertThat(edit(hana, target, dish + "\u0000x", body + "\u0000x").statusCode()).isEqualTo(400);
		assertThat(put(pathOf(target), JSON_TYPE, "{\"dishName\":" + dish + ",\"body\":" + body + "}", bearer(hana))
			.statusCode()).isEqualTo(400);
		assertThat(edit(hana, Long.MAX_VALUE, dish, body).statusCode()).isEqualTo(404);
		assertThat(put(pathOf(target), JSON_TYPE, json(dish, body)).statusCode()).isEqualTo(401);

		// 窓口は、実際の番号ではなく型で残す（401 は、窓口に入る前に断るので見ない）
		List<JsonNode> lines = requestLines(linesBefore);
		assertThat(lines).extracting(line -> line.get("status").asInt()).containsExactly(403, 200, 400, 400, 400, 404, 401);
		assertThat(lines.subList(0, 6)).extracting(line -> line.get("route").asString()).containsOnly("/api/posts/{id}");
		assertNotLogged(output, linesBefore, oldDish, oldBody, dish, body, name, hana, ken);
	}

	@Test
	void 保存に失敗したら500だけを返し前の中身が残りログにも中身を残さない(CapturedOutput output) throws Exception {
		String oldDish = "himitsumaeryori";
		String oldBody = "himitsumaekansou";
		String dish = "himitsuatoryori";
		String body = "himitsuatokansou";
		long target = createdPost(hana, oldDish, oldBody).get("id").asLong();
		Saved before = saved();
		int linesBefore = logLines().size();
		HttpResponse<String> response;
		// どの行も断る決まりを一時的に足す。この時の DB の例外の文には、保存しようとした中身がそのまま入る
		db.sql("alter table posts add constraint test_refuse_all check (false) not valid").update();
		try {
			response = edit(hana, target, dish, body);
		}
		finally {
			db.sql("alter table posts drop constraint test_refuse_all").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertThat(response.body()).doesNotContain(oldDish, oldBody, dish, body, "Exception", "test_refuse_all");
		assertThat(saved()).isEqualTo(before);
		assertThat(eventLines(linesBefore, "failure")).hasSize(1);
		assertNotLogged(output, linesBefore, oldDish, oldBody, dish, body, hana);
	}

	// ---- API を呼ぶ ----

	private static String pathOf(long id) {
		return POSTS + "/" + id;
	}

	private static String json(String dishName, String body) {
		return JSON.writeValueAsString(Map.of("dishName", dishName, "body", body));
	}

	private HttpResponse<String> edit(String token, long id, String dishName, String body) throws Exception {
		return put(pathOf(id), JSON_TYPE, json(dishName, body), bearer(token));
	}

	private HttpResponse<String> put(String path, String contentType, String body, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(path))
			.header("Content-Type", contentType)
			.PUT(BodyPublishers.ofString(body)), headers);
	}

	private static JsonNode edited(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	/** 400 で断り、何も変えず、ログには欄の名前だけを残す。 */
	private void assertInputRefused(long target, String dishName, String body, String fields) throws Exception {
		Saved before = saved();
		int linesBefore = logLines().size();

		assertThat(edit(hana, target, dishName, body).statusCode()).isEqualTo(400);

		assertThat(saved()).isEqualTo(before);
		assertThat(eventLines(linesBefore, "input_refused")).singleElement()
			.satisfies(line -> assertThat(line.get("fields").asString()).isEqualTo(fields));
	}

	/** 403 で断り、返事に中身を出さず、だれがどの投稿を直そうとしたかを 1 行残す。 */
	private void assertEditRefused(String token, long userId, long postId) throws Exception {
		Map<String, Object> row = db.sql("select dish_name, body from posts where id = ?").param(postId).query().singleRow();
		int linesBefore = logLines().size();

		HttpResponse<String> response = edit(token, postId, NEW_DISH, NEW_BODY);

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(response.body()).doesNotContain(row.get("dish_name").toString(), row.get("body").toString(), NEW_DISH,
				NEW_BODY, NAME, OTHER_NAME, "Exception");
		assertThat(eventLines(linesBefore, "post_edit_refused")).singleElement().satisfies(line -> {
			assertThat(line.get("level").asString()).isEqualTo("WARN");
			assertThat(line.get("userId").asLong()).isEqualTo(userId);
			assertThat(line.get("postId").asLong()).isEqualTo(postId);
		});
	}

	// ---- DB とフォルダーを見る ----

	/** 投稿の行（updated_at も含む全部の列）・写真の行・写真のファイルの、ある時の姿。前後で丸ごと比べる。 */
	private record Saved(List<String> posts, List<String> images, Map<Path, Integer> files) {
	}

	private Saved saved() throws IOException {
		// 0 番の投稿は無いので、全部になる
		return savedExcept(0);
	}

	/** 投稿の行だけは、target を除く。写真は、target の分も含む。 */
	private Saved savedExcept(long target) throws IOException {
		Map<Path, Integer> files = new LinkedHashMap<>();
		for (Path file : savedFiles()) {
			files.put(file, Arrays.hashCode(Files.readAllBytes(file)));
		}
		return new Saved(
				db.sql("select p::text from posts p where id <> ? order by id").param(target).query(String.class).list(),
				db.sql("select i::text from post_images i order by id").query(String.class).list(), files);
	}

	private String ownerAndCreatedAt(long id) {
		return db.sql("select user_id || ' ' || created_at from posts where id = ?").param(id).query(String.class).single();
	}

	private Instant time(String column, long id) {
		return db.sql("select " + column + " from posts where id = ?").param(id).query(OffsetDateTime.class).single().toInstant();
	}

	private void assertContent(long id, String dishName, String body) {
		assertThat(db.sql("select dish_name, body from posts where id = ?").param(id).query().singleRow())
			.containsEntry("dish_name", dishName)
			.containsEntry("body", body);
	}

}
