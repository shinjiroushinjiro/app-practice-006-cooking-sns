package com.example.hinata.pin;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 投稿を保存する（ピン止め）窓口。だれの分かは、access token の番号だけで決める。
 * スタンプと同じ理由で、「切り替える」ではなく「保存した状態にする」「していない状態にする」に分ける。
 * 保存した投稿の一覧は、投稿の返事を作る PostController にある。
 */
@RestController
public class PinController {

	private final PinMapper pins;

	PinController(PinMapper pins) {
		this.pins = pins;
	}

	@PutMapping("/api/posts/{id}/pin")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void pin(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		this.pins.insert(id, userId(jwt));
		checkPost(id);
	}

	@DeleteMapping("/api/posts/{id}/pin")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void unpin(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		this.pins.delete(id, userId(jwt));
		checkPost(id);
	}

	private void checkPost(long id) {
		if (!this.pins.postExists(id)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
	}

	private static long userId(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}

}
