package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** お知らせを見る・書く窓口の、受け入れ条件の API の分（権限は AnnouncementPermissionTests）。 */
class AnnouncementTests extends AnnouncementApiTestSupport {

	// ---- N1・N2 見る ----

	@Test
	void N1_固定中の物は件数に入れずに全部返しほかは新しい順に10件ずつ返す() throws Exception {
		created(announce(ken, "固定 1", "2027-01-05"));
		for (int i = 1; i <= 12; i++) {
			created(announce(ken, "お知らせ " + i, null));
		}
		created(announce(ken, "固定 2", "2027-02-01"));

		JsonNode first = news(hana, "");

		assertThat(bodiesOf(first.get("pinned"))).containsExactly("固定 2", "固定 1");
		assertThat(bodiesOf(first.get("announcements"))).containsExactlyElementsOf(numbered(12, 3));
		assertThat(hasMore(first)).isTrue();

		long last = first.get("announcements").get(9).get("id").asLong();
		JsonNode second = news(hana, "?before=" + last);

		assertThat(bodiesOf(second.get("pinned"))).containsExactly("固定 2", "固定 1");
		assertThat(bodiesOf(second.get("announcements"))).containsExactlyElementsOf(numbered(2, 1));
		assertThat(hasMore(second)).isFalse();
	}

	@Test
	void N1_ちょうど10件なら続きは無い() throws Exception {
		for (int i = 1; i <= 10; i++) {
			created(announce(ken, "お知らせ " + i, null));
		}

		assertThat(hasMore(news(hana, ""))).isFalse();
	}

	@Test
	void N2_1件も無ければ空を返す() throws Exception {
		JsonNode news = news(hana, "");

		assertThat(news.get("pinned")).isEmpty();
		assertThat(news.get("announcements")).isEmpty();
		assertThat(hasMore(news)).isFalse();
	}

	// ---- N4 書く ----

	@Test
	void N4_先生が書くと前後の空白を除き改行をそろえて残り生徒にも見える() throws Exception {
		JsonNode created = created(announce(ken, "　 1 行目\r\n2 行目 \n", null));

		assertThat(created.propertyNames()).containsExactlyInAnyOrder("id", "body", "createdAt", "pinnedUntil");
		assertThat(created.get("body").asString()).isEqualTo("1 行目\n2 行目");
		assertThat(created.get("pinnedUntil").isNull()).isTrue();
		createdAtOf(created);
		assertThat(news(hana, "").get("announcements")).containsExactly(created);
	}

	// ---- N5・N6 固定する日付 ----

	@Test
	void N5_今日は選べるが過ぎた日付は断る() throws Exception {
		assertThat(created(announce(ken, NEWS, "2027-01-05")).get("pinnedUntil").asString()).isEqualTo("2027-01-05");
		assertRefusedInput(NEWS, "2027-01-04", "pinnedUntil");

		// UTC ではまだ 01-05 でも、日本では 01-06 になっている
		TestClock.now = NEXT_DAY;
		assertRefusedInput(NEWS, "2027-01-05", "pinnedUntil");

		assertThat(savedNews()).hasSize(1);
	}

	/** 空の文字を「固定しない」と読むと、日付を忘れたまま、固定されずに載ってしまう。 */
	@ParameterizedTest
	@ValueSource(strings = { "", " ", "2027-02-30", "2027-1-6", "2027/01/06", "+12027-01-06", "2027-01-06T00:00:00Z", "あした" })
	void N5_日付として読めない物は断る(String pinnedUntil) throws Exception {
		assertRefusedInput(NEWS, pinnedUntil, "pinnedUntil");

		assertThat(savedNews()).isEmpty();
	}

	@Test
	void N6_日本時間でその日の終わりまで上に出て翌日から新しい順の場所に移る() throws Exception {
		created(announce(ken, "前", null));
		created(announce(ken, "固定", "2027-01-05"));
		created(announce(ken, "後", null));

		assertThat(bodiesOf(news(hana, "").get("pinned"))).containsExactly("固定");
		assertThat(bodiesOf(news(hana, "").get("announcements"))).containsExactly("後", "前");

		TestClock.now = NEXT_DAY;

		assertThat(news(hana, "").get("pinned")).isEmpty();
		assertThat(bodiesOf(news(hana, "").get("announcements"))).containsExactly("後", "固定", "前");
	}

	// ---- N8 本文 ----

	@Test
	void N8_500文字ちょうどまで書けて絵文字も1文字と数え1文字でも超えたら断る() throws Exception {
		created(announce(ken, "🍳".repeat(500), null));

		assertRefusedInput("🍳".repeat(501), null, "body");

		assertThat(savedNews()).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "　", "\n\t", "\u200b", "a\u0000b" })
	void N8_空や空白だけや使えない文字は断る(String body) throws Exception {
		assertRefusedInput(body, null, "body");

		assertThat(savedNews()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"body\":null}", "{\"body\":1}", "{\"body\":", "", "{\"body\":\"a\",\"pinnedUntil\":1}" })
	void N8_項目が無い時や形が違う時は断る(String json) throws Exception {
		assertThat(postRaw(ANNOUNCEMENTS, json, bearer(ken)).statusCode()).isEqualTo(400);

		assertThat(savedNews()).isEmpty();
	}

	/** 400 で断り、ログには欄の名前だけが残る。 */
	private void assertRefusedInput(String body, String pinnedUntil, String field) throws Exception {
		int linesBefore = logLines().size();

		assertThat(announce(ken, body, pinnedUntil).statusCode()).isEqualTo(400);

		assertThat(eventLines(linesBefore, "input_refused")).singleElement()
			.satisfies(line -> assertThat(line.get("fields").asString()).isEqualTo(field));
	}

	/** 「お知らせ from」から「お知らせ to」まで、番号の大きい順。 */
	private static List<String> numbered(int from, int to) {
		return IntStream.iterate(from, i -> i >= to, i -> i - 1).mapToObj(i -> "お知らせ " + i).toList();
	}

}
