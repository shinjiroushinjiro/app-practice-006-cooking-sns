package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** 自分の名前と一言を直す（PUT /api/me）受け入れ条件 U6・U9・U11 の、API の分。変わってよいのは、自分の行の 2 列だけ。 */
class EditProfileTests extends PostApiTestSupport {

	private static final String USERS = "/api/users/";

	private static final String THIRD_ID = "aoi01";

	private static final String BIO = "煮物が好きです";

	private static final String NEW_NAME = "あたらしいな（架空）";

	private static final String NEW_BIO = "パンも焼きます";

	// ---- U6 直す ----

	@Test
	void U6_直すと自分の名前と一言だけが変わりほかの列もほかの人も投稿もコメントも変わらない() throws Exception {
		prepareSamePeople();
		// 番号が真ん中の人が直す
		long target = userId(OTHER_ID);
		Saved expected = savedAfter(target, NEW_NAME, NEW_BIO);

		JsonNode edited = profileOf(saveProfile(ken, NEW_NAME, NEW_BIO));

		assertProfile(edited, target, NEW_NAME, NEW_BIO);
		assertThat(saved()).isEqualTo(expected);
		// 読む窓口でも、本人は新しく、ほかの人は前のまま
		// けんさんは、準備で先生の印を付けてある
		assertOwnProfile(get(ME, bearer(ken)), target, NEW_NAME, NEW_BIO, true);
		assertProfile(profileOf(get(USERS + target, bearer(hana))), target, NEW_NAME, NEW_BIO);
		assertOwnProfile(get(ME, bearer(hana)), userId(ID), NAME, BIO, false);
		assertProfile(profileOf(get(USERS + userId(THIRD_ID), bearer(ken))), userId(THIRD_ID), NAME, BIO);
	}

	@Test
	void U6_前に書いた投稿とコメントの名前も新しくなりほかの人の名前は変わらない() throws Exception {
		long hanaPost = createdPost(hana, DISH, BODY).get("id").asLong();
		long kenPost = createdPost(ken, DISH, BODY).get("id").asLong();
		for (long post : new long[] { hanaPost, kenPost }) {
			insertComment(post, ID);
			insertComment(post, OTHER_ID);
		}
		assertAuthorNames(hanaPost, kenPost, NAME);

		profileOf(saveProfile(hana, NEW_NAME, NEW_BIO));

		assertAuthorNames(hanaPost, kenPost, NEW_NAME);
	}

	@Test
	void U6_同じ内容で2回送っても2回とも成功し結果は同じ() throws Exception {
		prepareSamePeople();
		Saved expected = savedAfter(userId(ID), NEW_NAME, NEW_BIO);

		JsonNode first = profileOf(saveProfile(hana, NEW_NAME, NEW_BIO));
		JsonNode second = profileOf(saveProfile(hana, NEW_NAME, NEW_BIO));

		assertProfile(first, userId(ID), NEW_NAME, NEW_BIO);
		assertThat(second).isEqualTo(first);
		assertThat(saved()).isEqualTo(expected);
	}

	@Test
	void U6_一言を空にして消せて名前とほかの人の一言は残る() throws Exception {
		prepareSamePeople();
		Saved expected = savedAfter(userId(ID), NAME, "");

		assertProfile(profileOf(saveProfile(hana, NAME, "")), userId(ID), NAME, "");

		assertThat(saved()).isEqualTo(expected);
		assertOwnProfile(get(ME, bearer(hana)), userId(ID), NAME, "", false);
		assertProfile(profileOf(get(USERS + userId(ID), bearer(ken))), userId(ID), NAME, "");
	}

	// ---- U9 ほかの人の番号や、変えられない項目 ----

	@ParameterizedTest
	@CsvSource({ "true,false", "false,true", "true,true" })
	void U9_番号や印を本文やqueryに付けて送っても無視し変わるのは自分の名前と一言だけ(boolean inBody, boolean inQuery)
			throws Exception {
		prepareSamePeople();

		// けんさんだけが先生。2 人とも、相手の番号と、今と逆の先生の印を付ける
		assertExtraIgnored(hana, userId(ID), userId(OTHER_ID), true, inBody, inQuery);
		assertExtraIgnored(ken, userId(OTHER_ID), userId(ID), false, inBody, inQuery);
	}

	@Test
	void U9_番号を付けて直す窓口は無く先生でもほかの人の分は変えられない() throws Exception {
		prepareSamePeople();
		// 自分の窓口は使える（まだ何も作っていない時の 404 と区別する）
		profileOf(saveProfile(ken, NEW_NAME, NEW_BIO));
		Saved before = saved();
		String json = profileJson("にせもの（架空）", "にせの一言");

		for (long target : new long[] { userId(ID), userId(OTHER_ID) }) {
			for (String path : List.of(USERS + target, ME + "/" + target, "/api/users?id=" + target)) {
				for (String method : List.of("PUT", "PATCH", "POST")) {
					assertThat(sendJson(method, path, json, bearer(ken)).statusCode()).as("%s %s", method, path)
						.isIn(404, 405);
				}
			}
		}
		assertThat(saved()).isEqualTo(before);
	}

	// ---- U11 返さない物 ----

	@ParameterizedTest
	@CsvSource({ "false,false", "true,false", "false,true", "true,true" })
	void U11_ログインIDやhashや印や回数や保存先は項目名も値も返さない(boolean teacher, boolean suspended) throws Exception {
		long target = userId(ID);
		assertThat(db.sql("""
				update users set bio = ?, icon_path = 'himitsuicon.jpg', is_teacher = ?, is_suspended = ?,
				failed_count = 7654321, locked_until = '2031-05-06T07:08:09Z' where id = ?
				""").params(BIO, teacher, suspended, target).update()).isOne();
		String hash = db.sql("select password_hash from users where id = ?").param(target).query(String.class).single();
		String[] hidden = { ID, hash, "$2", "himitsuicon", "7654321", "2031-05-06" };

		HttpResponse<String> seenByOther = get(USERS + target, bearer(ken));
		HttpResponse<String> own = get(ME, bearer(hana));
		HttpResponse<String> edited = saveProfile(hana, NEW_NAME, NEW_BIO);

		assertProfile(profileOf(seenByOther), target, NAME, BIO);
		// 停止中の人が、残っている access token で自分の窓口を使えるかは、ここでは決めない
		if (!suspended || own.statusCode() == 200) {
			// 先生の印は、本人の窓口だけが返す（お知らせを書くボタンを出すかを決めるため）
			assertOwnProfile(own, target, NAME, BIO, teacher);
		}
		if (!suspended || edited.statusCode() == 200) {
			assertProfile(profileOf(edited), target, NEW_NAME, NEW_BIO);
		}
		for (HttpResponse<String> response : List.of(seenByOther, own, edited)) {
			assertThat(response.body()).doesNotContain(hidden);
		}
		for (HttpResponse<String> response : List.of(seenByOther, edited)) {
			assertThat(response.body()).doesNotContain("true", "false");
		}
	}

	// ---- ログと失敗 ----

	@Test
	void 名前と一言とログインIDとtokenをログに残さず窓口は型で残す(CapturedOutput output) throws Exception {
		String oldName = "himitsumaenamae";
		String oldBio = "himitsumaehitokoto";
		String name = "himitsuatonamae";
		String bio = "himitsuatohitokoto";
		long target = userId(ID);
		setProfile(ID, oldName, oldBio);
		int linesBefore = logLines().size();

		assertOwnProfile(get(ME, bearer(hana)), target, oldName, oldBio, false);
		assertProfile(profileOf(saveProfile(hana, name, bio)), target, name, bio);
		assertProfile(profileOf(get(USERS + target, bearer(ken))), target, name, bio);
		// 長すぎる中身と、引用符が無くて読めない JSON
		assertThat(saveProfile(hana, name.repeat(10), bio.repeat(50)).statusCode()).isEqualTo(400);
		assertThat(sendJson("PUT", ME, "{\"name\":" + name + ",\"bio\":" + bio + "}", bearer(hana)).statusCode())
			.isEqualTo(400);

		List<JsonNode> lines = requestLines(linesBefore);
		assertThat(lines).extracting(line -> line.get("status").asInt()).containsExactly(200, 200, 200, 400, 400);
		assertThat(lines).extracting(line -> line.get("route").asString())
			.containsExactly(ME, ME, "/api/users/{id}", ME, ME);
		assertNotLogged(output, linesBefore, oldName, oldBio, name, bio, ID, OTHER_ID, hana, ken);
	}

	@Test
	void 保存に失敗したら500だけを返し前の中身が残りログにも中身を残さない(CapturedOutput output) throws Exception {
		String oldName = "himitsumaenamae";
		String oldBio = "himitsumaehitokoto";
		String name = "himitsuatonamae";
		String bio = "himitsuatohitokoto";
		setProfile(ID, oldName, oldBio);
		Saved before = saved();
		int linesBefore = logLines().size();
		HttpResponse<String> response;
		// どの行も断る決まりを一時的に足す。この時の DB の例外の文には、行の中身がそのまま入る
		db.sql("alter table users add constraint test_refuse_all check (false) not valid").update();
		try {
			response = saveProfile(hana, name, bio);
		}
		finally {
			db.sql("alter table users drop constraint test_refuse_all").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertThat(response.body()).doesNotContain(oldName, oldBio, name, bio, ID, "Exception", "test_refuse_all");
		assertThat(saved()).isEqualTo(before);
		assertThat(eventLines(linesBefore, "failure")).hasSize(1);
		assertNotLogged(output, linesBefore, oldName, oldBio, name, bio, ID, hana);
	}

	// ---- API を呼ぶ ----

	private static String profileJson(String name, String bio) {
		return JSON.writeValueAsString(Map.of("name", name, "bio", bio));
	}

	private HttpResponse<String> saveProfile(String token, String name, String bio) throws Exception {
		return sendJson("PUT", ME, profileJson(name, bio), bearer(token));
	}

	private HttpResponse<String> sendJson(String method, String path, String json, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(path))
			.header("Content-Type", "application/json")
			.method(method, BodyPublishers.ofString(json)), headers);
	}

	/** 相手の番号や、変えられない項目を付けて直し、自分の名前と一言だけが変わることを確かめる。 */
	private void assertExtraIgnored(String token, long self, long other, boolean teacher, boolean inBody,
			boolean inQuery) throws Exception {
		Map<String, Object> body = new LinkedHashMap<>(Map.of("name", NEW_NAME, "bio", NEW_BIO));
		if (inBody) {
			body.putAll(Map.of("id", other, "userId", other, "user_id", other, "authorId", other));
			body.putAll(Map.of("loginId", "nise01", "login_id", "nise01", "password", "nisemono", "passwordHash",
					"nisemono", "password_hash", "nisemono"));
			body.putAll(Map.of("isTeacher", teacher, "is_teacher", teacher, "teacher", teacher, "isSuspended", true,
					"is_suspended", true, "suspended", true));
			body.putAll(Map.of("failedCount", 0, "failed_count", 0, "lockedUntil", "2001-01-01T00:00:00Z", "iconPath",
					"nise.jpg", "icon_path", "nise.jpg", "createdAt", "2001-01-01T00:00:00Z"));
		}
		String query = inQuery ? "?id=" + other + "&userId=" + other + "&authorId=" + other
				+ "&loginId=nise01&password=nisemono&isTeacher=" + teacher + "&isSuspended=true&name=nise&bio=nise" : "";
		Saved expected = savedAfter(self, NEW_NAME, NEW_BIO);

		HttpResponse<String> response = sendJson("PUT", ME + query, JSON.writeValueAsString(body), bearer(token));

		assertProfile(profileOf(response), self, NEW_NAME, NEW_BIO);
		assertThat(saved()).isEqualTo(expected);
	}

	// ---- 返事を読む ----

	private static JsonNode profileOf(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	/** 決めた 3 つの項目だけで、余分な物は返さない。 */
	private static void assertProfile(JsonNode profile, long id, String name, String bio) {
		assertThat(profile.propertyNames()).containsExactlyInAnyOrder("id", "name", "bio");
		assertValues(profile, id, name, bio);
	}

	/** 自分を読む窓口は、3 つの項目と、先生かどうかだけ。 */
	private static void assertOwnProfile(HttpResponse<String> response, long id, String name, String bio,
			boolean teacher) {
		JsonNode profile = profileOf(response);
		assertThat(profile.propertyNames()).containsExactlyInAnyOrder("id", "name", "bio", "isTeacher");
		assertThat(profile.get("isTeacher").isBoolean()).isTrue();
		assertThat(profile.get("isTeacher").asBoolean()).isEqualTo(teacher);
		assertValues(profile, id, name, bio);
	}

	private static void assertValues(JsonNode profile, long id, String name, String bio) {
		assertThat(profile.get("id").isIntegralNumber()).isTrue();
		assertThat(profile.get("id").asLong()).isEqualTo(id);
		assertThat(profile.get("name").isString()).isTrue();
		assertThat(profile.get("name").asString()).isEqualTo(name);
		assertThat(profile.get("bio").isString()).isTrue();
		assertThat(profile.get("bio").asString()).isEqualTo(bio);
	}

	/** 一覧・人の一覧・詳細・コメントの名前を、2 人のどちらが見ても確かめる。けんさんの名前は、いつも同じ。 */
	private void assertAuthorNames(long hanaPost, long kenPost, String hanaName) throws Exception {
		for (String token : List.of(hana, ken)) {
			assertThat(authorNames(postsOf(page(token, "")))).containsExactly(OTHER_NAME, hanaName);
			assertThat(authorNames(postsOf(profileOf(get(USERS + userId(ID) + "/posts", bearer(token))))))
				.containsExactly(hanaName);
			assertThat(authorNames(postsOf(profileOf(get(USERS + userId(OTHER_ID) + "/posts", bearer(token))))))
				.containsExactly(OTHER_NAME);
			assertDetailNames(token, hanaPost, hanaName, hanaName);
			assertDetailNames(token, kenPost, OTHER_NAME, hanaName);
		}
	}

	/** コメントは、はなさん、けんさんの順に 1 件ずつ付いている。 */
	private void assertDetailNames(String token, long post, String authorName, String hanaName) throws Exception {
		JsonNode detail = profileOf(get(POSTS + "/" + post, bearer(token)));
		assertThat(detail.get("post").get("authorName").asString()).isEqualTo(authorName);
		List<JsonNode> comments = new ArrayList<>();
		detail.get("comments").forEach(comments::add);
		assertThat(authorNames(comments)).containsExactly(hanaName, OTHER_NAME);
	}

	private static List<String> authorNames(List<JsonNode> nodes) {
		return nodes.stream().map(node -> node.get("authorName").asString()).toList();
	}

	// ---- DB を見る・変える ----

	/**
	 * 3 人の名前と一言を同じにして、番号のほかの物で行を選ぶ間違いも見つける。
	 * ほかの列には初めの値と違う値を入れ、うっかり初めの値に戻す間違いも見つける。
	 */
	private void prepareSamePeople() throws Exception {
		assertThat(register(THIRD_ID, PASSWORD).statusCode()).isEqualTo(201);
		for (String loginId : List.of(ID, OTHER_ID, THIRD_ID)) {
			setProfile(loginId, NAME, BIO);
		}
		db.sql("""
				update users set icon_path = login_id || '.jpg', failed_count = 3,
				locked_until = now() + interval '10 minutes', created_at = now() - interval '3 days'
				""").update();
		db.sql("update users set is_teacher = true where login_id = ?").param(OTHER_ID).update();
		db.sql("update users set is_suspended = true where login_id = ?").param(THIRD_ID).update();
		long hanaPost = createdPost(hana, DISH, BODY).get("id").asLong();
		long kenPost = createdPost(ken, DISH, BODY).get("id").asLong();
		for (long post : new long[] { hanaPost, kenPost }) {
			insertComment(post, ID);
			insertComment(post, OTHER_ID);
			db.sql("insert into stamps (post_id, user_id, kind) values (?, ?, 'like')").params(post, userId(ID)).update();
		}
	}

	private void setProfile(String loginId, String name, String bio) {
		assertThat(db.sql("update users set name = ?, bio = ? where login_id = ?").params(name, bio, loginId).update())
			.isOne();
	}

	private void insertComment(long postId, String loginId) {
		db.sql("insert into comments (post_id, user_id, body) values (?, ?, 'おいしそうですね')")
			.params(postId, userId(loginId))
			.update();
	}

	/** users の全部の行と列、ほかの表の全部の行の、ある時の姿。前後で丸ごと比べる。 */
	private record Saved(List<String> users, List<String> others) {
	}

	private Saved saved() {
		// 0 番の人はいないので、今のままの姿になる
		return savedAfter(0, "", "");
	}

	/** 今の姿のうち、その人の名前と一言だけを置き換えた姿。直した後にあるべき姿なので、直す前に読む。 */
	private Saved savedAfter(long userId, String name, String bio) {
		List<String> users = db.sql("""
				select (case when id = ? then to_jsonb(u) || jsonb_build_object('name', ?::text, 'bio', ?::text)
				else to_jsonb(u) end)::text from users u order by id
				""").params(userId, name, bio).query(String.class).list();
		List<String> others = db.sql("""
				select line from (
				select 'posts ' || p::text as line from posts p
				union all select 'post_images ' || i::text from post_images i
				union all select 'comments ' || c::text from comments c
				union all select 'stamps ' || s::text from stamps s
				union all select 'refresh_tokens ' || r::text from refresh_tokens r
				union all select 'invite_codes ' || v::text from invite_codes v) as lines order by line
				""").query(String.class).list();
		return new Saved(users, others);
	}

}
