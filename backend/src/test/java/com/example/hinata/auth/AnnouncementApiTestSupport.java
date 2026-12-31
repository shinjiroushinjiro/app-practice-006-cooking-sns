package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import tools.jackson.databind.JsonNode;

/** お知らせのテストで一緒に使う道具。けん（架空）さんが先生、はな（架空）さんが生徒。時計は、テストが好きな時刻に合わせる。 */
@Import(AnnouncementApiTestSupport.TestClock.class)
abstract class AnnouncementApiTestSupport extends PostApiTestSupport {

	static final String ANNOUNCEMENTS = "/api/announcements";

	static final String NEWS = "1 月の教室は、第 2 土曜日です";

	/** 日本時間の 2027-01-05 の、最後の 1 秒。UTC ではまだ 14 時台。 */
	static final Instant LAST_SECOND = Instant.parse("2027-01-05T14:59:59Z");

	/** 日本時間の 2027-01-06 の始まり。UTC の日付は、まだ 01-05。 */
	static final Instant NEXT_DAY = Instant.parse("2027-01-05T15:00:00Z");

	@BeforeEach
	void prepareTeacher() {
		TestClock.now = LAST_SECOND;
		setTeacher(OTHER_ID, true);
	}

	/** お知らせの「今日」だけを決める時計。token の期限には使われない。 */
	static class TestClock {

		static volatile Instant now = LAST_SECOND;

		@Bean
		@Primary
		Clock testClock() {
			return new Clock() {

				@Override
				public ZoneId getZone() {
					return ZoneOffset.UTC;
				}

				@Override
				public Clock withZone(ZoneId zone) {
					return Clock.fixed(now, zone);
				}

				@Override
				public Instant instant() {
					return now;
				}

			};
		}

	}

	void setTeacher(String loginId, boolean teacher) {
		assertThat(db.sql("update users set is_teacher = ? where login_id = ?").params(teacher, loginId).update())
			.isOne();
	}

	/** 固定しない時は、pinnedUntil に null を渡す。 */
	HttpResponse<String> announce(String token, String body, String pinnedUntil) throws Exception {
		Map<String, Object> input = new HashMap<>();
		input.put("body", body);
		input.put("pinnedUntil", pinnedUntil);
		return post(ANNOUNCEMENTS, input, bearer(token));
	}

	JsonNode news(String token, String query) throws Exception {
		HttpResponse<String> response = get(ANNOUNCEMENTS + query, bearer(token));
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode news = JSON.readTree(response.body());
		assertThat(news.propertyNames()).containsExactlyInAnyOrder("pinned", "announcements", "hasMore");
		return news;
	}

	static List<String> bodiesOf(JsonNode list) {
		assertThat(list.isArray()).isTrue();
		List<String> bodies = new ArrayList<>();
		for (JsonNode item : list) {
			bodies.add(item.get("body").asString());
		}
		return bodies;
	}

	/** 残っている全部のお知らせを「書いた人の番号 本文 日付」の形で、古い順に返す。 */
	List<String> savedNews() {
		return db
			.sql("select user_id || ' ' || body || ' ' || coalesce(pinned_until::text, '-') from announcements order by id")
			.query(String.class)
			.list();
	}

}
