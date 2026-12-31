package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** 投稿と一覧の受け入れ条件 P1〜P7 と、本人の確認（GET /api/me）、ログに中身が残らないこと。写真の決まりは PhotoTests。 */
class PostTests extends PostApiTestSupport {

	/** 絵文字 1 つ。code point では 1 文字、Java の length() では 2 文字。 */
	private static final String EMOJI = "\uD83C\uDF5B";

	/** 見た目は 1 つでも、code point では 5 文字の絵文字（家族）。 */
	private static final String FAMILY = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67";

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
		deleteSavedFiles();

		assertInputRefused(FAMILY.repeat(10) + "あ", BODY);
		assertInputRefused(DISH, FAMILY.repeat(100) + "あ");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "\u3000", " \u3000 " })
	void P3_空や空白だけなら断る(String blank) throws Exception {
		assertInputRefused(blank, BODY);
		assertInputRefused(DISH, blank);
	}

	/** 番号は code point。幅の無い空白・単語をつなぐ印・BOM・右から左へ書く印。 */
	@ParameterizedTest
	@ValueSource(ints = { 0x200B, 0x2060, 0xFEFF, 0x202E })
	void 見えない文字だけなら断る(int codePoint) throws Exception {
		assertInputRefused(Character.toString(codePoint), BODY);
		assertInputRefused(DISH, Character.toString(codePoint));
	}

	@Test
	void 感想は改行とタブを入れられ改行はLFにそろえて残る() throws Exception {
		// ブラウザーは、改行を CRLF にして送る
		String sent = "一行目\n二行目\r\n\r\n四行目\tタブの後";
		String body = "一行目\n二行目\n\n四行目\tタブの後";

		JsonNode created = createdPost(hana, DISH, sent);

		assertPost(created, NAME, DISH, body, true);
		assertPost(postsOf(page(ken, "")).getFirst(), NAME, DISH, body, false);
		assertSaved(created, DISH, body);
	}

	@Test
	void 感想の改行はCRLFで送られても1文字と数える() throws Exception {
		// LF にそろえると 500 文字ちょうど
		JsonNode created = createdPost(hana, DISH, "あ\r\n".repeat(249) + "あい");

		assertSaved(created, DISH, "あ\n".repeat(249) + "あい");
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

	@Test
	void 項目が無い時や送る形が違う時や壊れている時は断る() throws Exception {
		byte[] whole = form("煮物", "感想").photo(PHOTO).finished();
		Map<String, HttpResponse<String>> refused = new LinkedHashMap<>();
		// 項目が無い（写真は付ける）
		refused.put("料理名と感想が無い", postForm(new Form().photo(PHOTO), bearer(hana)));
		refused.put("感想が無い", postForm(new Form().text("dishName", "煮物").photo(PHOTO), bearer(hana)));
		refused.put("料理名が無い", postForm(new Form().text("body", "感想").photo(PHOTO), bearer(hana)));
		refused.put("何も無い", postForm(new Form(), bearer(hana)));
		// 壊れている・空
		refused.put("途中で切れている",
				postBytes(POSTS, Form.CONTENT_TYPE, form("煮物", "感想").photo(PHOTO).unfinished(), bearer(hana)));
		refused.put("本文が空", postBytes(POSTS, Form.CONTENT_TYPE, new byte[0], bearer(hana)));
		refused.put("区切りの文字を名乗らない", postBytes(POSTS, "multipart/form-data", whole, bearer(hana)));
		refused.forEach((reason, response) -> assertThat(response.statusCode()).as(reason).isEqualTo(400));

		// 前の形（JSON）と、ファイルを送れない形。415 は「その形は受け取らない」の番号
		assertThat(post(POSTS, Map.of("dishName", "煮物", "body", "感想"), bearer(hana)).statusCode()).isIn(400, 415);
		assertThat(postBytes(POSTS, "application/x-www-form-urlencoded",
				"dishName=a&body=b".getBytes(StandardCharsets.UTF_8), bearer(hana))
			.statusCode()).isIn(400, 415);
		assertNothingSaved();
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
		int filesBefore = savedFiles().size();

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			String[] headers = entry.getValue();
			assertUnauthorized(entry.getKey(), get(POSTS, headers));
			assertUnauthorized(entry.getKey(), get(POSTS + "?before=" + Long.MAX_VALUE, headers));
			assertUnauthorized(entry.getKey(), get(ME, headers));
			assertUnauthorized(entry.getKey(), postForm(form(DISH, BODY).photo(PHOTO), headers));
			// 入力が間違っていても、先にログインを確かめる
			assertUnauthorized(entry.getKey(), postForm(new Form(), headers));
		}
		assertThat(postCount()).isEqualTo(before);
		assertThat(savedFiles()).hasSize(filesBefore);
	}

	// ---- P5 他人の名前では投稿できない ----

	@Test
	void P5_ほかの人の番号や名前を付けて送っても本人の投稿になる() throws Exception {
		long kenId = userId(OTHER_ID);
		Form form = form(DISH, BODY).photo(PHOTO)
			.text("userId", kenId)
			.text("user_id", kenId)
			.text("authorId", kenId)
			.text("authorName", OTHER_NAME)
			.text("id", 999_999_999L)
			.text("createdAt", "2001-01-01T00:00:00Z")
			.text("mine", false);

		HttpResponse<String> response = postBytes(POSTS + "?userId=" + kenId + "&authorName=x", Form.CONTENT_TYPE,
				form.finished(), bearer(hana));

		JsonNode created = created(response);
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

	/** Java の long に入る一番大きい数より 1 大きい数と、一番小さい数より 1 小さい数。 */
	@ParameterizedTest
	@ValueSource(strings = { "9223372036854775808", "-9223372036854775809" })
	void beforeが桁あふれの時は断る(String before) throws Exception {
		assertThat(get(POSTS + "?before=" + before, bearer(hana)).statusCode()).isEqualTo(400);
	}

	@ParameterizedTest
	@ValueSource(longs = { 0, -1, Long.MIN_VALUE })
	void beforeが0や負の数の時は投稿があっても空の一覧を返す(long before) throws Exception {
		insertPosts(1);

		JsonNode page = page(hana, "?before=" + before);

		assertThat(postsOf(page)).isEmpty();
		assertThat(hasMore(page)).isFalse();
	}

	@Test
	void 一覧のSQLの回数は投稿が1件でも10件でも写真が4枚ずつでも変わらない() throws Exception {
		insertImages(insertPosts(1).getFirst(), 1);
		SqlCounter.COUNT.set(0);
		assertThat(postsOf(page(hana, ""))).singleElement().satisfies(post -> assertThat(imageIdsOf(post)).hasSize(1));
		int forOne = SqlCounter.COUNT.get();

		db.sql("delete from posts").update();
		for (long postId : insertPosts(10)) {
			insertImages(postId, 4);
		}
		SqlCounter.COUNT.set(0);
		assertThat(postsOf(page(hana, ""))).hasSize(10).allSatisfy(post -> assertThat(imageIdsOf(post)).hasSize(4));

		// 0 回だと、数えられていないのに成功してしまう
		assertThat(forOne).isPositive();
		assertThat(SqlCounter.COUNT.get()).isEqualTo(forOne);
	}

	// ---- GET /api/me ----

	@Test
	void 自分の番号と名前と一言だけを返しほかの人の番号を付けても変わらない() throws Exception {
		assertMe(get(ME, bearer(hana)), userId(ID), NAME);
		assertMe(get(ME, bearer(ken)), userId(OTHER_ID), OTHER_NAME);
		assertMe(get(ME + "?id=" + userId(OTHER_ID) + "&userId=" + userId(OTHER_ID), bearer(hana)), userId(ID), NAME);
	}

	// ---- 外のサイト ----

	@ParameterizedTest
	@CsvSource({ "Origin,http://evil.example", "Origin,null", "Sec-Fetch-Site,cross-site", "Sec-Fetch-Site,same-site" })
	void 外のサイトからはログインしていても読めず投稿もできない(String header, String value) throws Exception {
		long imageId = imageIdsOf(createdPost(hana, DISH, BODY)).getFirst();
		String[] headers = { "Authorization", "Bearer " + hana, header, value };

		for (HttpResponse<String> response : List.of(get(POSTS, headers), get(ME, headers), get(IMAGES + imageId, headers),
				postForm(form(DISH, BODY).photo(PHOTO), headers))) {
			assertThat(response.statusCode()).isEqualTo(403);
			assertThat(response.body()).isEmpty();
		}
		assertThat(postCount()).isOne();
		assertThat(savedFiles()).hasSize(1);
	}

	@Test
	void このアプリの画面からは読めて投稿もできる() throws Exception {
		String[] headers = { "Authorization", "Bearer " + hana, "Origin", "http://127.0.0.1:5173", "Sec-Fetch-Site",
				"same-origin" };

		JsonNode created = created(postForm(form(DISH, BODY).photo(PHOTO), headers));
		assertThat(get(POSTS, headers).statusCode()).isEqualTo(200);
		assertThat(get(ME, headers).statusCode()).isEqualTo(200);
		assertThat(get(IMAGES + imageIdsOf(created).getFirst(), headers).statusCode()).isEqualTo(200);
	}

	// ---- ログ ----

	@Test
	void ログインした人の呼び出しの行に本人の番号を付ける() throws Exception {
		int linesBefore = logLines().size();

		createdPost(hana, DISH, BODY);
		page(ken, "");
		assertThat(get(ME, bearer(hana)).statusCode()).isEqualTo(200);
		assertThat(postForm(form("", BODY).photo(PHOTO), bearer(ken)).statusCode()).isEqualTo(400);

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
		// 断る時（長すぎる・制御文字・前の形の JSON・途中で切れた形・数字でない before・ログインなし）
		assertThat(postForm(form(dish.repeat(10), body.repeat(50)).photo(PHOTO), bearer(hana)).statusCode()).isEqualTo(400);
		assertThat(postForm(form(dish + "\u0000x", body + "\u0000x").photo(PHOTO), bearer(hana)).statusCode())
			.isEqualTo(400);
		assertThat(post(POSTS, Map.of("dishName", dish, "body", body), bearer(hana)).statusCode()).isIn(400, 415);
		assertThat(postBytes(POSTS, Form.CONTENT_TYPE, form(dish, body).unfinished(), bearer(hana)).statusCode())
			.isEqualTo(400);
		assertThat(get(POSTS + "?before=" + dish, bearer(hana)).statusCode()).isEqualTo(400);
		assertThat(postForm(form(dish, body).photo(PHOTO)).statusCode()).isEqualTo(401);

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
			response = postForm(form(dish, body).photo(PHOTO), bearer(hana));
		}
		finally {
			db.sql("alter table posts drop constraint test_refuse_all").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertThat(response.body()).doesNotContain(dish, body, "Exception", "test_refuse_all");
		assertNothingSaved();
		// 失敗したこと自体は、だれの呼び出しかと一緒に追える
		assertThat(eventLines(linesBefore, "failure")).hasSize(1);
		assertThat(requestLines(linesBefore)).singleElement()
			.matches(line -> line.has("userId") && line.get("userId").asLong() == userId(ID));
		assertNotLogged(output, linesBefore, dish, body, hana);
	}

	// ---- 返事と DB を見る ----

	private void assertMe(HttpResponse<String> response, long id, String name) {
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode me = JSON.readTree(response.body());
		assertThat(me.propertyNames()).containsExactlyInAnyOrder("id", "name", "bio", "isTeacher");
		assertThat(me.get("id").isIntegralNumber()).isTrue();
		assertThat(me.get("id").asLong()).isEqualTo(id);
		assertThat(me.get("name").asString()).isEqualTo(name);
	}

	/** 写真は正しい物を付けるので、断られる理由は文字だけになる。 */
	private void assertInputRefused(String dishName, String body) throws Exception {
		HttpResponse<String> response = postForm(form(dishName, body).photo(PHOTO), bearer(hana));

		assertThat(response.statusCode()).isEqualTo(400);
		assertNothingSaved();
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

}
