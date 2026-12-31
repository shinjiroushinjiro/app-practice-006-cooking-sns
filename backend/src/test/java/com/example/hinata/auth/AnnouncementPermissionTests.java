package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;

/** お知らせを書けるのは先生だけ（受け入れ条件の N3・N7・N10 の API の分）。 */
class AnnouncementPermissionTests extends AnnouncementApiTestSupport {

	@Test
	void N7_生徒が送ると403で何も残らず断ったことだけがログに残る(CapturedOutput output) throws Exception {
		String secret = "himitsunooshirase";
		int linesBefore = logLines().size();

		assertThat(announce(hana, secret, null).statusCode()).isEqualTo(403);
		assertThat(announce(hana, secret, "2027-01-05").statusCode()).isEqualTo(403);

		assertThat(savedNews()).isEmpty();
		assertThat(eventLines(linesBefore, "announcement_refused")).hasSize(2)
			.allSatisfy(line -> assertThat(line.get("userId").asLong()).isEqualTo(userId(ID)));
		assertNotLogged(output, linesBefore, secret, hana);
	}

	@Test
	void N7_生徒が先生だと名乗ったり先生の番号を付けたりしても書けない() throws Exception {
		long teacher = userId(OTHER_ID);

		HttpResponse<String> response = post(ANNOUNCEMENTS + "?isTeacher=true&userId=" + teacher,
				Map.of("body", NEWS, "isTeacher", true, "teacher", true, "userId", teacher, "authorId", teacher),
				bearer(hana));

		assertThat(response.statusCode()).isEqualTo(403);
		assertThat(savedNews()).isEmpty();
	}

	@Test
	void N7_先生の印を外すと同じtokenでもその時から書けない() throws Exception {
		created(announce(ken, NEWS, null));
		setTeacher(OTHER_ID, false);

		assertThat(announce(ken, "印を外した後", null).statusCode()).isEqualTo(403);

		assertThat(savedNews()).containsExactly(userId(OTHER_ID) + " " + NEWS + " -");
	}

	@Test
	void 先生がほかの人の番号を付けて送っても本人が書いた物になる() throws Exception {
		created(post(ANNOUNCEMENTS, Map.of("body", NEWS, "userId", userId(ID)), bearer(ken)));

		assertThat(savedNews()).containsExactly(userId(OTHER_ID) + " " + NEWS + " -");
	}

	@Test
	void N3_先生かどうかは本人の窓口だけが返しほかの人には見せない() throws Exception {
		assertThat(teacherFlagOf(ken)).isTrue();
		assertThat(teacherFlagOf(hana)).isFalse();

		JsonNode seenByOther = JSON.readTree(get("/api/users/" + userId(OTHER_ID), bearer(hana)).body());

		assertThat(seenByOther.propertyNames()).containsExactlyInAnyOrder("id", "name", "bio");
	}

	@Test
	void N10_ログインしていない人は見ることも書くこともできない() throws Exception {
		created(announce(ken, NEWS, null));

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			assertUnauthorized(entry.getKey(), get(ANNOUNCEMENTS, entry.getValue()));
			assertUnauthorized(entry.getKey(), post(ANNOUNCEMENTS, Map.of("body", "だれか"), entry.getValue()));
		}

		assertThat(savedNews()).hasSize(1);
	}

	private boolean teacherFlagOf(String token) throws Exception {
		JsonNode me = JSON.readTree(get(ME, bearer(token)).body());
		assertThat(me.has("isTeacher")).as("isTeacher がある").isTrue();
		assertThat(me.get("isTeacher").isBoolean()).isTrue();
		return me.get("isTeacher").asBoolean();
	}

}
