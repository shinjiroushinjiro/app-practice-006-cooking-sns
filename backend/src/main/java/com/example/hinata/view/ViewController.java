package com.example.hinata.view;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 投稿を見たことを記録する窓口。だれが見たかは、access token の番号だけで決める。
 * 返事は、初めてでも 2 回目でも自分の投稿でも同じ。人数は、投稿の返事で本人にだけ返す。
 */
@RestController
public class ViewController {

	private final ViewMapper views;

	ViewController(ViewMapper views) {
		this.views = views;
	}

	@PutMapping("/api/posts/{id}/view")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void view(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		this.views.insert(id, Long.parseLong(jwt.getSubject()));
		if (!this.views.postExists(id)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
	}

}
