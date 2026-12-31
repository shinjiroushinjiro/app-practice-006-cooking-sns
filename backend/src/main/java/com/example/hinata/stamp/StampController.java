package com.example.hinata.stamp;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * スタンプの窓口。押した人は、access token の番号で決める。
 * 「切り替える」ではなく「押した状態にする」「押していない状態にする」なので、同じ内容が 2 回届いても結果は同じ。
 */
@RestController
public class StampController {

	private final StampService stamps;

	StampController(StampService stamps) {
		this.stamps = stamps;
	}

	@PutMapping("/api/posts/{id}/stamps/{kind}")
	Changed press(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @PathVariable String kind) {
		checkKind(kind);
		return changed(stamps.press(id, userId(jwt), kind));
	}

	@DeleteMapping("/api/posts/{id}/stamps/{kind}")
	Changed cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @PathVariable String kind) {
		checkKind(kind);
		return changed(stamps.cancel(id, userId(jwt), kind));
	}

	private static void checkKind(String kind) {
		if (!Stamp.KINDS.contains(kind)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
	}

	private static Changed changed(List<Stamp> current) {
		if (current == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return new Changed(current);
	}

	private static long userId(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}

	/** その投稿の、今のスタンプ。 */
	record Changed(List<Stamp> stamps) {
	}

}
