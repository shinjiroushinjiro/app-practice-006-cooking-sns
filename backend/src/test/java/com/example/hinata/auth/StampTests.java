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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** スタンプ（PUT・DELETE /api/posts/{id}/stamps/{kind}）の受け入れ条件 S1〜S5・S8〜S11 の、API の分。 */
class StampTests extends PostApiTestSupport {

	/** 応援・いいね・おいしそう。画面に並べる順。 */
	private static final List<String> KINDS = List.of("cheer", "like", "yummy");

	private static final String NONE = "cheer=0 like=0 yummy=0";

	// ---- S1 見る ----

	@Test
	void S1_一覧でも投稿した時の返事でも3種類が決まった順で出る() throws Exception {
		JsonNode created = createdPost(hana, DISH, BODY);
		long target = created.get("id").asLong();
		assertThat(stampsOf(created)).isEqualTo(NONE);
		assertThat(shown(hana, target)).isEqualTo(NONE);

		// 並びと逆の順に押しても、出る順は変わらない
		press(ken, target, "yummy");
		press(ken, target, "cheer");

		assertThat(shown(ken, target)).isEqualTo("cheer=1* like=0 yummy=1*");
		assertThat(shown(hana, target)).isEqualTo("cheer=1 like=0 yummy=1");
	}

	@Test
	void S1_一覧のSQLの回数は投稿とスタンプが増えても変わらない() throws Exception {
		insertStamps(insertPosts(1).getFirst(), ID, "like");
		SqlCounter.COUNT.set(0);
		assertThat(postsOf(page(hana, ""))).hasSize(1);
		int forOne = SqlCounter.COUNT.get();

		for (long post : insertPosts(9)) {
			insertStamps(post, ID, "cheer", "like", "yummy");
			insertStamps(post, OTHER_ID, "cheer", "like", "yummy");
		}
		SqlCounter.COUNT.set(0);
		assertThat(postsOf(page(hana, ""))).hasSize(10);

		assertThat(forOne).isPositive();
		assertThat(SqlCounter.COUNT.get()).isEqualTo(forOne);
	}

	// ---- S2〜S4 押す・取り消す ----

	@Test
	void S2_押すとその投稿のその種類だけが1増えほかの投稿は変わらない() throws Exception {
		List<Long> posts = insertPosts(3);
		long target = posts.get(1);

		assertThat(press(ken, target, "like")).isEqualTo("cheer=0 like=1* yummy=0");

		assertThat(shown(ken, target)).isEqualTo("cheer=0 like=1* yummy=0");
		assertThat(shown(ken, posts.get(0))).isEqualTo(NONE);
		assertThat(shown(ken, posts.get(2))).isEqualTo(NONE);
		assertThat(rows()).containsExactly(row(target, OTHER_ID, "like"));
	}

	@Test
	void S3_取り消すと自分の分だけが減りほかの人とほかの種類とほかの投稿は残る() throws Exception {
		List<Long> posts = insertPosts(2);
		long target = posts.get(0);
		long another = posts.get(1);
		insertStamps(target, ID, "like", "yummy");
		insertStamps(target, OTHER_ID, "like");
		insertStamps(another, ID, "like");

		assertThat(cancel(hana, target, "like")).isEqualTo("cheer=0 like=1 yummy=1*");

		assertThat(rows()).containsExactlyInAnyOrder(row(target, ID, "yummy"), row(target, OTHER_ID, "like"),
				row(another, ID, "like"));
		assertThat(shown(ken, target)).isEqualTo("cheer=0 like=1* yummy=1");
		// 取り消した後に、もう一度押せる
		assertThat(press(hana, target, "like")).isEqualTo("cheer=0 like=2* yummy=1*");
	}

	@Test
	void S4_3種類とも押せて自分の投稿にも押せて2人の分が足される() throws Exception {
		long target = insertPosts(1).getFirst();
		for (String kind : KINDS) {
			press(hana, target, kind);
			press(ken, target, kind);
		}

		assertThat(shown(hana, target)).isEqualTo("cheer=2* like=2* yummy=2*");
		assertThat(rows()).hasSize(6);
	}

	@Test
	void 人の投稿の一覧と直した時の返事にもスタンプが出る() throws Exception {
		long target = createdPost(hana, DISH, BODY).get("id").asLong();
		press(ken, target, "cheer");
		press(hana, target, "like");

		JsonNode author = JSON.readTree(get("/api/users/" + userId(ID) + "/posts", bearer(ken)).body());
		assertThat(stampsOf(postsOf(author).getFirst())).isEqualTo("cheer=1* like=1 yummy=0");

		HttpResponse<String> edited = send(HttpRequest.newBuilder(uri(POSTS + "/" + target))
			.header("Content-Type", "application/json")
			.PUT(BodyPublishers.ofString(JSON.writeValueAsString(Map.of("dishName", "新しい料理", "body", BODY)))),
				bearer(hana));
		assertThat(edited.statusCode()).isEqualTo(200);
		assertThat(stampsOf(JSON.readTree(edited.body()))).isEqualTo("cheer=1 like=1* yummy=0");
	}

	// ---- S5 二度押し ----

	@Test
	void S5_同じ内容が2回届いても結果は同じ() throws Exception {
		long target = insertPosts(1).getFirst();

		assertThat(press(ken, target, "yummy")).isEqualTo("cheer=0 like=0 yummy=1*");
		assertThat(press(ken, target, "yummy")).isEqualTo("cheer=0 like=0 yummy=1*");
		assertThat(rows()).hasSize(1);

		assertThat(cancel(ken, target, "yummy")).isEqualTo(NONE);
		assertThat(cancel(ken, target, "yummy")).isEqualTo(NONE);
		assertThat(rows()).isEmpty();
	}

	@Test
	void S5_同時に何度も届いても1人1回になりどれも失敗しない() throws Exception {
		long target = insertPosts(1).getFirst();
		List<Callable<Integer>> calls = new ArrayList<>();
		for (int i = 0; i < 16; i++) {
			String token = (i % 2 == 0) ? hana : ken;
			calls.add(() -> put(target, "like", bearer(token)).statusCode());
		}

		try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
			for (Future<Integer> status : threads.invokeAll(calls)) {
				assertThat(status.get()).isEqualTo(200);
			}
		}

		assertThat(shown(hana, target)).isEqualTo("cheer=0 like=2* yummy=0");
		assertThat(rows()).hasSize(2);
	}

	// ---- S8〜S10 断る ----

	@Test
	void S8_無い投稿や消えた投稿は404になり何も残らない() throws Exception {
		List<Long> posts = insertPosts(2);
		press(ken, posts.get(0), "like");
		db.sql("delete from posts where id = ?").param(posts.get(0)).update();
		press(ken, posts.get(1), "like");

		for (long missing : new long[] { posts.get(0), 0, -1, Long.MAX_VALUE }) {
			assertThat(put(missing, "like", bearer(ken)).statusCode()).as("押す %d", missing).isEqualTo(404);
			assertThat(delete(missing, "like", bearer(ken)).statusCode()).as("取り消す %d", missing).isEqualTo(404);
		}

		assertThat(rows()).containsExactly(row(posts.get(1), OTHER_ID, "like"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "love", "LIKE", "like%20", "%20like", "いいね", "like,yummy", "%00", "0" })
	void S9_決まりに無い種類は400で断り何も変わらない(String kind) throws Exception {
		long target = insertPosts(1).getFirst();
		press(ken, target, "like");
		List<String> before = rows();

		assertThat(put(target, kind, bearer(ken)).statusCode()).isEqualTo(400);
		assertThat(delete(target, kind, bearer(ken)).statusCode()).isEqualTo(400);

		assertThat(rows()).isEqualTo(before);
	}

	@Test
	void S10_ログインしていない人や使えないtokenでは押せず取り消せない() throws Exception {
		long target = insertPosts(1).getFirst();
		press(hana, target, "like");
		List<String> before = rows();

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			String[] headers = entry.getValue();
			assertUnauthorized(entry.getKey(), put(target, "cheer", headers));
			assertUnauthorized(entry.getKey(), delete(target, "like", headers));
			// 投稿や種類が間違っていても、先にログインを確かめる
			assertUnauthorized(entry.getKey(), put(Long.MAX_VALUE, "love", headers));
		}
		assertThat(rows()).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからは押せず取り消せない(String header, String value) throws Exception {
		long target = insertPosts(1).getFirst();
		press(hana, target, "like");
		List<String> before = rows();

		assertThat(put(target, "cheer", "Authorization", "Bearer " + hana, header, value).statusCode()).isEqualTo(403);
		assertThat(delete(target, "like", "Authorization", "Bearer " + hana, header, value).statusCode()).isEqualTo(403);

		assertThat(rows()).isEqualTo(before);
	}

	@Test
	void ほかの人の番号を付けてもその人の分にはならない() throws Exception {
		long target = insertPosts(1).getFirst();
		press(hana, target, "like");
		String asHana = "?userId=" + userId(ID) + "&viewerId=" + userId(ID);

		assertThat(put(target, "cheer" + asHana, bearer(ken)).statusCode()).isEqualTo(200);
		assertThat(delete(target, "like" + asHana, bearer(ken)).statusCode()).isEqualTo(200);

		assertThat(rows()).containsExactlyInAnyOrder(row(target, ID, "like"), row(target, OTHER_ID, "cheer"));
	}

	// ---- S11 投稿を消す ----

	@Test
	void S11_投稿を消すとその投稿のスタンプだけが一緒に消える() throws Exception {
		long target = createdPost(hana, DISH, BODY).get("id").asLong();
		long another = createdPost(hana, DISH, BODY).get("id").asLong();
		for (long post : new long[] { target, another }) {
			press(hana, post, "like");
			press(ken, post, "like");
		}

		assertThat(send(HttpRequest.newBuilder(uri(POSTS + "/" + target)).DELETE(), bearer(hana)).statusCode())
			.isEqualTo(204);

		assertThat(rows()).containsExactlyInAnyOrder(row(another, ID, "like"), row(another, OTHER_ID, "like"));
	}

	// ---- ログ ----

	@Test
	void ログには窓口の型だけを残し名前とtokenと料理名を残さない(CapturedOutput output) throws Exception {
		String dish = "himitsuryori";
		String name = "himitsunamae";
		rename(ID, name);
		long target = createdPost(hana, dish, BODY).get("id").asLong();
		int linesBefore = logLines().size();

		press(hana, target, "like");
		cancel(hana, target, "like");
		assertThat(put(target, "himitsushurui", bearer(hana)).statusCode()).isEqualTo(400);
		assertThat(put(Long.MAX_VALUE, "like", bearer(hana)).statusCode()).isEqualTo(404);

		List<JsonNode> lines = requestLines(linesBefore);
		assertThat(lines).extracting(line -> line.get("status").asInt()).containsExactly(200, 200, 400, 404);
		assertThat(lines).extracting(line -> line.get("route").asString())
			.containsOnly("/api/posts/{id}/stamps/{kind}");
		assertNotLogged(output, linesBefore, dish, name, hana, "himitsushurui");
	}

	// ---- API を呼ぶ ----

	private HttpResponse<String> put(long postId, String kind, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(pathOf(postId, kind))).PUT(BodyPublishers.noBody()), headers);
	}

	private HttpResponse<String> delete(long postId, String kind, String... headers) throws Exception {
		return send(HttpRequest.newBuilder(uri(pathOf(postId, kind))).DELETE(), headers);
	}

	private static String pathOf(long postId, String kind) {
		return POSTS + "/" + postId + "/stamps/" + kind;
	}

	private String press(String token, long postId, String kind) throws Exception {
		return changed(put(postId, kind, bearer(token)));
	}

	private String cancel(String token, long postId, String kind) throws Exception {
		return changed(delete(postId, kind, bearer(token)));
	}

	/** 200 で、その投稿の今のスタンプだけを返す。 */
	private static String changed(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode body = JSON.readTree(response.body());
		assertThat(body.propertyNames()).containsExactly("stamps");
		return stampsOf(body);
	}

	/** みんなの一覧に出ている、その投稿のスタンプ。 */
	private String shown(String token, long postId) throws Exception {
		return postsOf(page(token, "")).stream()
			.filter(post -> post.get("id").asLong() == postId)
			.map(StampTests::stampsOf)
			.findFirst()
			.orElseThrow();
	}

	/** 「cheer=1* like=0 yummy=2」の形にする。* は、見ている人が押した印。 */
	private static String stampsOf(JsonNode node) {
		assertThat(node.has("stamps")).as("stamps がある").isTrue();
		List<String> stamps = new ArrayList<>();
		for (JsonNode stamp : node.get("stamps")) {
			assertThat(stamp.propertyNames()).containsExactlyInAnyOrder("kind", "count", "pressed");
			assertThat(stamp.get("count").isIntegralNumber()).isTrue();
			assertThat(stamp.get("pressed").isBoolean()).isTrue();
			stamps.add(stamp.get("kind").asString() + "=" + stamp.get("count").asLong()
					+ (stamp.get("pressed").asBoolean() ? "*" : ""));
		}
		return String.join(" ", stamps);
	}

	// ---- DB を見る・変える ----

	private void insertStamps(long postId, String loginId, String... kinds) {
		for (String kind : kinds) {
			db.sql("insert into stamps (post_id, user_id, kind) values (?, ?, ?)")
				.params(postId, userId(loginId), kind)
				.update();
		}
	}

	private List<String> rows() {
		return db.sql("select post_id || ' ' || user_id || ' ' || kind from stamps order by post_id, user_id, kind")
			.query(String.class)
			.list();
	}

	private String row(long postId, String loginId, String kind) {
		return postId + " " + userId(loginId) + " " + kind;
	}

}
