package com.example.hinata.user;

import com.example.hinata.user.MeMapper.Me;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** ログインしている本人の番号と名前を返す窓口（右上の表示に使う）。 */
@RestController
public class MeController {

	private final MeMapper users;

	public MeController(MeMapper users) {
		this.users = users;
	}

	@GetMapping("/api/me")
	Me me(@AuthenticationPrincipal Jwt jwt) {
		return users.find(Long.parseLong(jwt.getSubject()));
	}

}
