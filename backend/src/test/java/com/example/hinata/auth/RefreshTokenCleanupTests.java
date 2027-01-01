package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import tools.jackson.databind.JsonNode;

/** 期限が切れた refresh token の記録だけが消えること。使える記録を消すと、全員がログインし直しになる。 */
class RefreshTokenCleanupTests extends AuthApiTestSupport {

	private static final String CLEANED = "refresh_tokens_cleaned";

	private static final String FAILED = "refresh_tokens_clean_failed";

	@Autowired
	private RefreshTokenCleaner cleaner;

	@Autowired
	private ScheduledTaskHolder schedule;

	@Test
	void 期限内の記録は1つも消えずログインが続き期限切れだけが消える() throws Exception {
		assertThat(register("ken01", PASSWORD).statusCode()).isEqualTo(201);
		db.sql("delete from refresh_tokens").update();
		// 本物の token。残り 1 分と、ログインした直後
		String almostOver = refreshTokenOf(login(ID, PASSWORD));
		db.sql("update refresh_tokens set expires_at = now() + interval '1 minute'").update();
		String fresh = refreshTokenOf(login(ID, PASSWORD));
		String others = refreshTokenOf(login("ken01", PASSWORD));
		insert("期限内で無効", "1 minute", true);
		List<String> valid = hashes();
		assertThat(valid).hasSize(4);
		insert("切れたばかり", "-1 second", false);
		insert("切れて無効", "-1 second", true);
		insert("ずっと前", "-400 days", false);

		cleaner.clean();

		assertThat(hashes()).isEqualTo(valid);
		for (String token : List.of(almostOver, fresh, others)) {
			assertThat(refresh(token).statusCode()).isEqualTo(200);
		}
		assertThat(db.sql("select count(*) from users").query(Integer.class).single()).isEqualTo(2);
	}

	@Test
	void 消した件数だけがログに残り消す物が無い日も0件と残る(CapturedOutput output) throws Exception {
		insert("himitsu-1", "-1 day", false);
		insert("himitsu-2", "-1 day", false);
		int linesBefore = logLines().size();

		cleaner.clean();
		cleaner.clean();

		assertThat(events(linesBefore, CLEANED)).extracting(line -> line.get("count").asInt()).containsExactly(2, 0);
		assertThat(output.getAll()).doesNotContain("himitsu-");
	}

	@Test
	void 失敗しても止まらず種類だけがログに残り次の回で消える(CapturedOutput output) throws Exception {
		insert("himitsu-1", "-1 day", false);
		int linesBefore = logLines().size();
		try {
			// 例外の文に、記録の中身が入るようにする
			db.sql("""
					create function test_refuse_clean() returns trigger language plpgsql as
					$$ begin raise exception 'himitsureigai %', old.token_hash; end $$
					""").update();
			db.sql("""
					create trigger test_refuse_clean before delete on refresh_tokens
					for each row execute function test_refuse_clean()
					""").update();

			cleaner.clean();
		}
		finally {
			// トリガーも一緒に外れる
			db.sql("drop function if exists test_refuse_clean() cascade").update();
		}

		assertThat(refreshTokenCount()).isOne();
		assertThat(events(linesBefore, CLEANED)).isEmpty();
		assertThat(events(linesBefore, FAILED)).singleElement().satisfies(line -> {
			assertThat(line.get("level").asString()).isEqualTo("ERROR");
			assertThat(line.get("errorType").asString()).contains("Exception");
		});
		assertThat(output.getAll()).doesNotContain("himitsu");
		assertThat(String.join("\n", logLines().stream().skip(linesBefore).toList())).doesNotContain("himitsu");

		cleaner.clean();
		assertThat(refreshTokenCount()).isZero();
	}

	@Test
	void 一日に1回動くように予約されている() {
		assertThat(schedule.getScheduledTasks()).extracting(ScheduledTask::getTask)
			.filteredOn(task -> task.toString().contains(RefreshTokenCleaner.class.getName()))
			.singleElement()
			.isInstanceOfSatisfying(FixedDelayTask.class,
					task -> assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofDays(1)));
	}

	private void insert(String hash, String expiresIn, boolean revoked) {
		db.sql("""
				insert into refresh_tokens (user_id, token_hash, expires_at, revoked_at)
				values (?, ?, now() + ?::interval, case when ? then now() end)
				""").params(userId(ID), hash, expiresIn, revoked).update();
	}

	private List<String> hashes() {
		return db.sql("select token_hash from refresh_tokens order by id").query(String.class).list();
	}

	private List<JsonNode> events(int linesBefore, String event) throws IOException {
		return logLines().stream()
			.skip(linesBefore)
			.map(JSON::readTree)
			.filter(line -> line.has("event") && line.get("event").asString().equals(event))
			.toList();
	}

}
