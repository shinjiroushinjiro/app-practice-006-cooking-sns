package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

/** 投稿と一覧の受け入れ条件 P1〜P7 と、本人の確認（GET /api/me）、ログに中身が残らないこと。 */
@Import(PostTests.SqlCounter.class)
class PostTests extends AuthApiTestSupport {

	private static final String POSTS = "/api/posts";

	private static final String ME = "/api/me";

	private static final String OTHER_ID = "ken01";

	private static final String OTHER_NAME = "けん（架空）";

	private static final String DISH = "かぼちゃの煮物";

	private static final String BODY = "甘くできました";

	/** 絵文字 1 つ。code point では 1 文字、Java の length() では 2 文字。 */
	private static final String EMOJI = "\uD83C\uDF5B";

	/** 見た目は 1 つでも、code point では 5 文字の絵文字（家族）。 */
	private static final String FAMILY = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67";

	@Value("${app.token-key}")
	private String tokenKey;

	/** はな（架空）さんの access token。 */
	private String hana;

	/** けん（架空）さんの access token。 */
	private String ken;

	@BeforeEach
	void prepareTwoPeople() throws Exception {
		assertThat(register(OTHER_ID, PASSWORD).statusCode()).isEqualTo(201);
		rename(OTHER_ID, OTHER_NAME);
		hana = accessTokenOf(login(ID, PASSWORD));
		ken = accessTokenOf(login(OTHER_ID, PASSWORD));
	}

	// ---- P1・P2・P6 投稿と一覧 ----

	@Test
	void P1_投稿すると一覧の一番上に名前と日時と料理名と感想が出る() throws Exception {
		createdPost(ken, "先にあった料理", "先の感想");

		JsonNode created = createdPost(hana, DISH, BODY);

		assertPost(created, NAME, DISH, BODY, true);
		assertThat(createdAtOf(created)).isCloseTo(Instant.now(), within(2, ChronoUnit.MINUTES));
		JsonNode top = postsOf(page(hana, "")).getFirst();
		assertPost(top, NAME, DISH, BODY, true);
		assertThat(top.get("id").asLong()).isEqualTo(created.get("id").asLong());
		assertThat(createdAtOf(top)).isCloseTo(createdAtOf(created), within(1, ChronoUnit.MILLIS));
		// DB にも、同じ物が本人の番号で残る
		assertThat(ownerOf(created)).isEqualTo(userId(ID));
		OffsetDateTime saved = db.sql("select created_at from posts where id = ?")
			.param(created.get("id").asLong())
			.query(OffsetDateTime.class)
			.single();
		assertThat(createdAtOf(created)).isCloseTo(saved.toInstant(), within(1, ChronoUnit.MILLIS));
	}

	@Test
	void P2_別の生徒にも同じ投稿が新しい順に見え本人の投稿だけmineになる() throws Exception {
		long first = createdPost(hana, "一番目", "一の感想").get("id").asLong();
		long second = createdPost(ken, "二番目", "二の感想").get("id").asLong();
		long third = createdPost(hana, "三番目", "三の感想").get("id").asLong();

		List<JsonNode> seenByHana = postsOf(page(hana, ""));
		List<JsonNode> seenByKen = postsOf(page(ken, ""));

		assertThat(idsOf(seenByHana)).containsExactly(third, second, first);
		assertPost(seenByHana.get(0), NAME, "三番目", "三の感想", true);
		assertPost(seenByHana.get(1), OTHER_NAME, "二番目", "二の感想", false);
		assertPost(seenByHana.get(2), NAME, "一番目", "一の感想", true);
		assertThat(idsOf(seenByKen)).containsExactly(third, second, first);
		assertPost(seenByKen.get(0), NAME, "三番目", "三の感想", false);
		assertPost(seenByKen.get(1), OTHER_NAME, "二番目", "二の感想", true);
		assertPost(seenByKen.get(2), NAME, "一番目", "一の感想", false);
	}

	@Test
	void 同じ名前の別の人の投稿はmineにならない() throws Exception {
		rename(OTHER_ID, NAME);
		createdPost(hana, DISH, BODY);

		assertPost(postsOf(page(ken, "")).getFirst(), NAME, DISH, BODY, false);
		assertPost(postsOf(page(hana, "")).getFirst(), NAME, DISH, BODY, true);
	}

	@Test
	void 並び順は日時ではなく番号の大きい順() throws Exception {
		// 番号が大きいほど、日時は古い形にする
		List<Long> ids = insertPosts(3);

		assertThat(idsOf(postsOf(page(hana, "")))).containsExactlyElementsOf(ids.reversed());
	}

	@Test
	void P6_投稿が0件なら空の一覧を返す() throws Exception {
		JsonNode page = page(hana, "");

		assertThat(postsOf(page)).isEmpty();
		assertThat(hasMore(page)).isFalse();
	}

	// ---- P3 入力の決まり ----

	@Test
	void 前後の空白は全角も除いて保存し中の空白は残す() throws Exception {
		JsonNode created = createdPost(hana, " \u3000かぼちゃ\u3000の 煮物\u3000 ", "\u3000 甘く\u3000できた 。 \u3000");

		assertPost(created, NAME, "かぼちゃ\u3000の 煮物", "甘く\u3000できた 。", true);
		assertSaved(created, "かぼちゃ\u3000の 煮物", "甘く\u3000できた 。");
	}

	@ParameterizedTest
	@CsvSource({ "1,1", "50,500" })
	void P3_上限ちょうどまで投稿でき絵文字も1文字と数える(int dishLength, int bodyLength) throws Exception {
		for (String letter : List.of("あ", EMOJI)) {
			String dish = letter.repeat(dishLength);
			String body = letter.repeat(bodyLength);
			// 空白は、除いてから数える
			JsonNode created = createdPost(hana, "\u3000" + dish + " ", " " + body + "\u3000");
			assertSaved(created, dish, body);
		}
	}

	@Test
	void P3_上限を1文字でも超えたら断る() throws Exception {
		for (String letter : List.of("あ", EMOJI)) {
			assertInputRefused(letter.repeat(51), BODY);
			assertInputRefused(DISH, letter.repeat(501));
		}
	}

	@Test
	void P3_つないだ絵文字は見た目ではなくcode_pointで数える() throws Exception {
		assertSaved(createdPost(hana, FAMILY.repeat(10), FAMILY.repeat(100)), FAMILY.repeat(10), FAMILY.repeat(100));
		db.sql("delete from posts").update();

		assertInputRefused(FAMILY.repeat(10) + "あ", BODY);
		assertInputRefused(DISH, FAMILY.repeat(100) + "あ");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "\u3000", " \u3000 " })
	void P3_空や空白だけなら断る(String blank) throws Exception {
		assertInputRefused(blank, BODY);
		assertInputRefused(DISH, blank);
	}

	@Test
	void 感想は改行とタブを入れられそのまま残る() throws Exception {
		String body = "一行目\n二行目\r\n\r\n四行目\tタブの後";

		JsonNode created = createdPost(hana, DISH, body);

		assertPost(created, NAME, DISH, body, true);
		assertPost(postsOf(page(ken, "")).getFirst(), NAME, DISH, body, false);
		assertSaved(created, DISH, body);
	}

	/** 番号は code point。NUL・タブ・LF・CR・ESC・DEL・NEL。 */
	@ParameterizedTest
	@ValueSource(ints = { 0x00, 0x09, 0x0A, 0x0D, 0x1B, 0x7F, 0x85 })
	void 料理名の途中に改行や制御文字があれば断る(int codePoint) throws Exception {
		assertInputRefused("かぼちゃ" + Character.toString(codePoint) + "煮物", BODY);
	}

	/** 番号は code point。CR は、LF が続かない 1 つだけの形。タブは、貼り付けた文章に入るので通す。 */
	@ParameterizedTest
	@ValueSource(ints = { 0x00, 0x0D, 0x1B, 0x7F, 0x85 })
	void 感想の途中に改行とタブのほかの制御文字があれば断る(int codePoint) throws Exception {
		assertInputRefused(DISH, "甘く" + Character.toString(codePoint) + "できた");
	}

	@ParameterizedTest
	@ValueSource(strings = {
			// 項目が無い・null
			"{}", "{\"dishName\":\"煮物\"}", "{\"body\":\"感想\"}", "{\"dishName\":null,\"body\":\"感想\"}",
			"{\"dishName\":\"煮物\",\"body\":null}",
			// 型が違う
			"{\"dishName\":123,\"body\":\"感想\"}", "{\"dishName\":\"煮物\",\"body\":123}",
			"{\"dishName\":true,\"body\":\"感想\"}", "{\"dishName\":\"煮物\",\"body\":false}",
			"{\"dishName\":[\"煮物\"],\"body\":\"感想\"}", "{\"dishName\":\"煮物\",\"body\":{\"a\":\"感想\"}}",
			"[]", "\"煮物\"", "null",
			// 壊れている・空
			"{\"dishName\":\"煮物\",\"body\":\"感想\"", "{dishName", "" })
	void 項目が無い時や型が違う時やJSONが壊れている時は断る(String json) throws Exception {
		HttpResponse<String> response = postRaw(POSTS, json, bearer(hana));

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(postCount()).isZero();
	}

	@Test
	void 記号はそのまま文字として残る() throws Exception {
		String dish = "<b>\"煮物\"</b> & '; --";
		String body = "<script>alert(1)</script> \\n %s ${x} #{y}";

		JsonNode created = createdPost(hana, dish, body);

		assertPost(created, NAME, dish, body, true);
		assertPost(postsOf(page(hana, "")).getFirst(), NAME, dish, body, true);
		assertSaved(created, dish, body);
	}

	// ---- P4 ログインしていない人 ----

	@Test
	void P4_ログインしていない人や使えないtokenでは読むことも投稿もできない() throws Exception {
		createdPost(hana, DISH, BODY);
		int before = postCount();
		HttpResponse<String> login = login(ID, PASSWORD);
		Instant now = Instant.now();
		// 同じ作り方の、期限内の token は通る（下の期限切れが、期限だけの理由で断られると分かる）
		String handmade = signedToken(userId(ID), now.plusSeconds(600), Base64.getDecoder().decode(tokenKey));
		assertThat(get(ME, bearer(handmade)).statusCode()).isEqualTo(200);
		String[] parts = hana.split("\\.");

		Map<String, String[]> refused = new LinkedHashMap<>();
		refused.put("token が無い", new String[0]);
		refused.put("でたらめ", bearer("nisemono"));
		refused.put("Bearer が無い", new String[] { "Authorization", hana });
		refused.put("期限切れ", bearer(
				signedToken(userId(ID), now.minusSeconds(5), Base64.getDecoder().decode(tokenKey))));
		refused.put("別の鍵の署名", bearer(signedToken(userId(ID), now.plusSeconds(600), new byte[32])));
		refused.put("署名なし", bearer(encode("{\"alg\":\"none\"}") + "." + parts[1] + "."));
		refused.put("別の人の中身に差し替え", bearer(parts[0] + "." + ken.split("\\.")[1] + "." + parts[2]));
		refused.put("refresh token", bearer(refreshTokenOf(login)));
		refused.put("Cookie だけ", new String[] { "Cookie", COOKIE_NAME + "=" + refreshTokenOf(login) });

		for (Map.Entry<String, String[]> entry : refused.entrySet()) {
			String[] headers = entry.getValue();
			assertUnauthorized(entry.getKey(), get(POSTS, headers));
			assertUnauthorized(entry.getKey(), get(POSTS + "?before=" + Long.MAX_VALUE, headers));
			assertUnauthorized(entry.getKey(), get(ME, headers));
			assertUnauthorized(entry.getKey(), post(POSTS, Map.of("dishName", DISH, "body", BODY), headers));
			// 入力が間違っていても、先にログインを確かめる
			assertUnauthorized(entry.getKey(), post(POSTS, Map.of(), headers));
		}
		assertThat(postCount()).isEqualTo(before);
	}

	// ---- P5 他人の名前では投稿できない ----

	@Test
	void P5_ほかの人の番号や名前を付けて送っても本人の投稿になる() throws Exception {
		long kenId = userId(OTHER_ID);
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("dishName", DISH);
		body.put("body", BODY);
		body.put("userId", kenId);
		body.put("user_id", kenId);
		body.put("authorId", kenId);
		body.put("authorName", OTHER_NAME);
		body.put("id", 999_999_999L);
		body.put("createdAt", "2001-01-01T00:00:00Z");
		body.put("mine", false);

		HttpResponse<String> response = post(POSTS + "?userId=" + kenId + "&authorName=x", body, bearer(hana));

		assertThat(response.statusCode()).isEqualTo(201);
		JsonNode created = JSON.readTree(response.body());
		assertPost(created, NAME, DISH, BODY, true);
		assertThat(created.get("id").asLong()).isNotEqualTo(999_999_999L);
		assertThat(createdAtOf(created)).isCloseTo(Instant.now(), within(2, ChronoUnit.MINUTES));
		assertThat(ownerOf(created)).isEqualTo(userId(ID));
		assertThat(postCount()).isOne();
		assertPost(postsOf(page(ken, "")).getFirst(), NAME, DISH, BODY, false);
	}

	// ---- P7 10 件ずつ ----

	@ParameterizedTest
	@CsvSource({ "9,9,false", "10,10,false", "11,10,true" })
	void P7_一度に最大10件で続きがある時だけhasMoreになる(int total, int shown, boolean more) throws Exception {
		List<Long> newestFirst = insertPosts(total).reversed();

		JsonNode page = page(hana, "");

		assertThat(idsOf(postsOf(page))).containsExactlyElementsOf(newestFirst.subList(0, shown));
		assertThat(hasMore(page)).isEqualTo(more);
	}

	@ParameterizedTest
	@CsvSource({ "11,1,false", "20,10,false", "21,10,true" })
	void P7_beforeを付けると続きだけを返す(int total, int shown, boolean more) throws Exception {
		List<Long> newestFirst = insertPosts(total).reversed();

		JsonNode next = page(hana, "?before=" + newestFirst.get(9));

		assertThat(idsOf(postsOf(next))).containsExactlyElementsOf(newestFirst.subList(10, 10 + shown));
		assertThat(hasMore(next)).isEqualTo(more);
	}

	@Test
	void P7_読んでいる間に投稿が増えても続きに同じ投稿が出ず抜けも無い() throws Exception {
		List<Long> newestFirst = insertPosts(15).reversed();
		List<Long> first = idsOf(postsOf(page(hana, "")));
		for (int i = 0; i < 3; i++) {
			createdPost(ken, "後から来た料理", "後の感想");
		}

		JsonNode next = page(hana, "?before=" + first.getLast());

		List<Long> read = new ArrayList<>(first);
		read.addAll(idsOf(postsOf(next)));
		assertThat(read).containsExactlyElementsOf(newestFirst);
		assertThat(hasMore(next)).isFalse();
	}

	@Test
	void beforeの投稿が消えていても続きを返し一番古い投稿の前は空になる() throws Exception {
		List<Long> ids = insertPosts(3);
		db.sql("delete from posts where id = ?").param(ids.get(1)).update();

		JsonNode next = page(hana, "?before=" + ids.get(1));
		JsonNode end = page(hana, "?before=" + ids.get(0));

		assertThat(idsOf(postsOf(next))).containsExactly(ids.get(0));
		assertThat(hasMore(next)).isFalse();
		assertThat(postsOf(end)).isEmpty();
		assertThat(hasMore(end)).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1a", "1.5", "1%20or%201=1" })
	void beforeが数字でない時は断る(String before) throws Exception {
		assertThat(get(POSTS + "?before=" + before, bearer(hana)).statusCode()).isEqualTo(400);
	}

	@Test
	void 一覧のSQLの回数は投稿が1件でも10件でも変わらない() throws Exception {
		insertPosts(1);
		SqlCounter.COUNT.set(0);
		page(hana, "");
		int forOne = SqlCounter.COUNT.get();

		insertPosts(9);
		SqlCounter.COUNT.set(0);
		assertThat(postsOf(page(hana, ""))).hasSize(10);

		// 0 回だと、数えられていないのに成功してしまう
		assertThat(forOne).isPositive();
		assertThat(SqlCounter.COUNT.get()).isEqualTo(forOne);
	}

	/** MyBatis が DB に送る SQL を数える。投稿 1 件ごとに問い合わせる形（N+1）を見つけるため。 */
	@Intercepts(@Signature(type = StatementHandler.class, method = "prepare",
			args = { Connection.class, Integer.class }))
	static class SqlCounter implements Interceptor {

		static final AtomicInteger COUNT = new AtomicInteger();

		@Override
		public Object intercept(Invocation invocation) throws Throwable {
			COUNT.incrementAndGet();
			return invocation.proceed();
		}

	}

	// ---- GET /api/me ----

	@Test
	void 自分の番号と名前だけを返しほかの人の番号を付けても変わらない() throws Exception {
		assertMe(get(ME, bearer(hana)), userId(ID), NAME);
		assertMe(get(ME, bearer(ken)), userId(OTHER_ID), OTHER_NAME);
		assertMe(get(ME + "?id=" + userId(OTHER_ID) + "&userId=" + userId(OTHER_ID), bearer(hana)), userId(ID), NAME);
	}

	// ---- 外のサイト ----

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからはログインしていても読めず投稿もできない(String header, String value) throws Exception {
		createdPost(hana, DISH, BODY);
		String[] headers = { "Authorization", "Bearer " + hana, header, value };

		for (HttpResponse<String> response : List.of(get(POSTS, headers), get(ME, headers),
				post(POSTS, Map.of("dishName", DISH, "body", BODY), headers))) {
			assertThat(response.statusCode()).isEqualTo(403);
			assertThat(response.body()).isEmpty();
		}
		assertThat(postCount()).isOne();
	}

	@Test
	void このアプリの画面からは読めて投稿もできる() throws Exception {
		String[] headers = { "Authorization", "Bearer " + hana, "Origin", "http://127.0.0.1:5173", "Sec-Fetch-Site",
				"same-origin" };

		assertThat(post(POSTS, Map.of("dishName", DISH, "body", BODY), headers).statusCode()).isEqualTo(201);
		assertThat(get(POSTS, headers).statusCode()).isEqualTo(200);
		assertThat(get(ME, headers).statusCode()).isEqualTo(200);
	}

	// ---- ログ ----

	@Test
	void ログインした人の呼び出しの行に本人の番号を付ける() throws Exception {
		int linesBefore = logLines().size();

		createdPost(hana, DISH, BODY);
		page(ken, "");
		assertThat(get(ME, bearer(hana)).statusCode()).isEqualTo(200);
		assertThat(post(POSTS, Map.of("dishName", "", "body", BODY), bearer(ken)).statusCode()).isEqualTo(400);

		List<JsonNode> lines = requestLines(linesBefore);
		assertThat(lines).extracting(line -> line.get("status").asInt()).containsExactly(201, 200, 200, 400);
		assertThat(lines).extracting(line -> line.get("route").asString()).containsExactly(POSTS, POSTS, ME, POSTS);
		assertThat(lines).allMatch(line -> line.has("userId"));
		assertThat(lines).extracting(line -> line.get("userId").asLong())
			.containsExactly(userId(ID), userId(OTHER_ID), userId(ID), userId(OTHER_ID));
	}

	@Test
	void ログインしていない呼び出しの行に前の人の番号が残らない() throws Exception {
		// サーバーは thread を使い回すので、どの thread も 1 度は使われるように、多めに呼ぶ
		int times = 30;
		int linesBefore = logLines().size();
		for (int i = 0; i < times; i++) {
			assertThat(get(ME, bearer(hana)).statusCode()).isEqualTo(200);
		}
		assertThat(requestLines(linesBefore)).hasSize(times)
			.allMatch(line -> line.has("userId") && line.get("userId").asLong() == userId(ID));

		int linesMiddle = logLines().size();
		for (int i = 0; i < times; i++) {
			assertThat(get(POSTS).statusCode()).isEqualTo(401);
			assertThat(get(POSTS, bearer("nisemono")).statusCode()).isEqualTo(401);
			assertThat(refresh(null).statusCode()).isEqualTo(401);
		}
		assertThat(requestLines(linesMiddle)).hasSize(times * 3).noneMatch(line -> line.has("userId"));
	}

	@Test
	void 料理名と感想と名前とtokenをログに残さない(CapturedOutput output) throws Exception {
		String dish = "himitsu-no-ryori";
		String body = "himitsu-no-kansou";
		String name = "himitsu-no-namae";
		rename(ID, name);
		int linesBefore = logLines().size();

		// うまくいく時
		assertPost(createdPost(hana, dish, body), name, dish, body, true);
		assertThat(postsOf(page(ken, ""))).hasSize(1);
		assertMe(get(ME, bearer(hana)), userId(ID), name);
		// 断る時（長すぎる・制御文字・型違い・壊れた JSON・数字でない before・ログインなし）
		assertThat(post(POSTS, Map.of("dishName", dish.repeat(10), "body", body.repeat(50)), bearer(hana)).statusCode())
			.isEqualTo(400);
		assertThat(post(POSTS, Map.of("dishName", dish + "\u0000x", "body", body + "\u0000x"), bearer(hana)).statusCode())
			.isEqualTo(400);
		assertThat(postRaw(POSTS, "{\"dishName\":[\"" + dish + "\"],\"body\":\"" + body + "\"}", bearer(hana)).statusCode())
			.isEqualTo(400);
		assertThat(postRaw(POSTS, "{\"dishName\":\"" + dish + "\",\"body\":" + body, bearer(hana)).statusCode())
			.isEqualTo(400);
		assertThat(get(POSTS + "?before=" + dish, bearer(hana)).statusCode()).isEqualTo(400);
		assertThat(post(POSTS, Map.of("dishName", dish, "body", body)).statusCode()).isEqualTo(401);

		assertThat(requestLines(linesBefore)).hasSize(9);
		assertNotLogged(output, linesBefore, dish, body, name, hana, ken);
	}

	@Test
	void 保存に失敗した時も500だけを返し中身をログに残さない(CapturedOutput output) throws Exception {
		String dish = "himitsu-no-ryori";
		String body = "himitsu-no-kansou";
		int linesBefore = logLines().size();
		HttpResponse<String> response;
		// どの行も断る決まりを一時的に足す。この時の DB の例外の文には、保存しようとした中身がそのまま入る
		db.sql("alter table posts add constraint test_refuse_all check (false) not valid").update();
		try {
			response = post(POSTS, Map.of("dishName", dish, "body", body), bearer(hana));
		}
		finally {
			db.sql("alter table posts drop constraint test_refuse_all").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertThat(response.body()).doesNotContain(dish, body, "Exception", "test_refuse_all");
		assertThat(postCount()).isZero();
		// 失敗したこと自体は、だれの呼び出しかと一緒に追える
		assertThat(eventLines(linesBefore, "failure")).hasSize(1);
		assertThat(requestLines(linesBefore)).singleElement()
			.matches(line -> line.has("userId") && line.get("userId").asLong() == userId(ID));
		assertNotLogged(output, linesBefore, dish, body, hana);
	}

	// ---- API を呼ぶ ----

	private static String[] bearer(String token) {
		return new String[] { "Authorization", "Bearer " + token };
	}

	private HttpResponse<String> get(String path, String... headers) throws IOException, InterruptedException {
		return send(HttpRequest.newBuilder(uri(path)), headers);
	}

	private JsonNode createdPost(String token, String dishName, String body) throws Exception {
		HttpResponse<String> response = post(POSTS, Map.of("dishName", dishName, "body", body), bearer(token));
		assertThat(response.statusCode()).isEqualTo(201);
		return JSON.readTree(response.body());
	}

	private JsonNode page(String token, String query) throws Exception {
		HttpResponse<String> response = get(POSTS + query, bearer(token));
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode page = JSON.readTree(response.body());
		assertThat(page.propertyNames()).containsExactlyInAnyOrder("posts", "hasMore");
		return page;
	}

	/** このアプリの決まり（HS256）で、token を手で作る。期限を自由に決めるため。 */
	private static String signedToken(long userId, Instant expiresAt, byte[] key) throws Exception {
		String content = encode("{\"alg\":\"HS256\"}") + "." + encode("{\"sub\":\"" + userId + "\",\"iat\":"
				+ expiresAt.minusSeconds(900).getEpochSecond() + ",\"exp\":" + expiresAt.getEpochSecond() + "}");
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(key, "HmacSHA256"));
		byte[] signature = mac.doFinal(content.getBytes(StandardCharsets.US_ASCII));
		return content + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
	}

	private static String encode(String json) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
	}

	// ---- 返事を読む ----

	/** 1 件の形。決めた項目だけで、ログイン ID や利用者の番号などの余分な物は返さない。 */
	private void assertPost(JsonNode post, String authorName, String dishName, String body, boolean mine) {
		assertThat(post.propertyNames()).containsExactlyInAnyOrder("id", "authorName", "dishName", "body", "createdAt",
				"mine");
		assertThat(post.get("id").isIntegralNumber()).isTrue();
		assertThat(post.get("authorName").asString()).isEqualTo(authorName);
		assertThat(post.get("dishName").asString()).isEqualTo(dishName);
		assertThat(post.get("body").asString()).isEqualTo(body);
		assertThat(post.get("mine").isBoolean()).isTrue();
		assertThat(post.get("mine").asBoolean()).as("mine").isEqualTo(mine);
		createdAtOf(post);
	}

	/** ISO 8601 の文字として読めなければ失敗する。 */
	private static Instant createdAtOf(JsonNode post) {
		assertThat(post.get("createdAt").isString()).isTrue();
		return OffsetDateTime.parse(post.get("createdAt").asString()).toInstant();
	}

	private static List<JsonNode> postsOf(JsonNode page) {
		assertThat(page.get("posts").isArray()).isTrue();
		List<JsonNode> posts = new ArrayList<>();
		for (JsonNode post : page.get("posts")) {
			posts.add(post);
		}
		return posts;
	}

	private static List<Long> idsOf(List<JsonNode> posts) {
		return posts.stream().map(post -> post.get("id").asLong()).toList();
	}

	private static boolean hasMore(JsonNode page) {
		assertThat(page.get("hasMore").isBoolean()).isTrue();
		return page.get("hasMore").asBoolean();
	}

	private void assertMe(HttpResponse<String> response, long id, String name) {
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode me = JSON.readTree(response.body());
		assertThat(me.propertyNames()).containsExactlyInAnyOrder("id", "name");
		assertThat(me.get("id").isIntegralNumber()).isTrue();
		assertThat(me.get("id").asLong()).isEqualTo(id);
		assertThat(me.get("name").asString()).isEqualTo(name);
	}

	private void assertUnauthorized(String reason, HttpResponse<String> response) {
		assertThat(response.statusCode()).as(reason).isEqualTo(401);
		assertThat(response.body()).as(reason).isEmpty();
	}

	private void assertInputRefused(String dishName, String body) throws Exception {
		HttpResponse<String> response = post(POSTS, Map.of("dishName", dishName, "body", body), bearer(hana));

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(postCount()).isZero();
	}

	// ---- DB を見る・変える ----

	private void rename(String loginId, String name) {
		assertThat(db.sql("update users set name = ? where login_id = ?").params(name, loginId).update()).isOne();
	}

	/** はな（架空）さんの投稿を直接入れ、番号を古い順に返す。日時は、番号と逆の順にする。 */
	private List<Long> insertPosts(int count) {
		List<Long> ids = new ArrayList<>();
		for (int i = 1; i <= count; i++) {
			ids.add(db.sql("""
					insert into posts (user_id, dish_name, body, created_at)
					values (?, ?, ?, now() - make_interval(hours => ?)) returning id
					""").params(userId(ID), "料理" + i, "感想" + i, i).query(Long.class).single());
		}
		return ids;
	}

	private int postCount() {
		return db.sql("select count(*) from posts").query(Integer.class).single();
	}

	private long ownerOf(JsonNode post) {
		return db.sql("select user_id from posts where id = ?")
			.param(post.get("id").asLong())
			.query(Long.class)
			.single();
	}

	private void assertSaved(JsonNode post, String dishName, String body) {
		Map<String, Object> row = db.sql("select dish_name, body from posts where id = ?")
			.param(post.get("id").asLong())
			.query()
			.singleRow();
		assertThat(row).containsEntry("dish_name", dishName).containsEntry("body", body);
	}

	// ---- ログを見る ----

	private List<JsonNode> requestLines(int linesBefore) throws IOException {
		return eventLines(linesBefore, "request");
	}

	/** ファイルのログのうち、linesBefore 行より後の、その出来事の行。 */
	private List<JsonNode> eventLines(int linesBefore, String event) throws IOException {
		return logLines().stream()
			.skip(linesBefore)
			.map(JSON::readTree)
			.filter(line -> line.has("event") && line.get("event").asString().equals(event))
			.toList();
	}

	private void assertNotLogged(CapturedOutput output, int linesBefore, String... words) throws IOException {
		assertThat(output.getAll()).doesNotContain(words);
		assertThat(String.join("\n", logLines().stream().skip(linesBefore).toList())).doesNotContain(words);
	}

}
