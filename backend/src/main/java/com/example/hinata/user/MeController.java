package com.example.hinata.user;

import java.util.stream.Collectors;

import com.example.hinata.user.ProfileMapper.Profile;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** ログインしている本人の番号・名前・一言の窓口。だれの分かは、access token だけで決める。 */
@RestController
public class MeController {

	private static final Logger log = LoggerFactory.getLogger(MeController.class);

	private final ProfileMapper profiles;

	private final MeMapper me;

	MeController(ProfileMapper profiles, MeMapper me) {
		this.profiles = profiles;
		this.me = me;
	}

	@GetMapping("/api/me")
	Profile me(@AuthenticationPrincipal Jwt jwt) {
		return this.profiles.find(userId(jwt));
	}

	@PutMapping(path = "/api/me", consumes = MediaType.APPLICATION_JSON_VALUE)
	Profile update(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ProfileRequest request) {
		return this.me.update(userId(jwt), request.name(), request.bio());
	}

	/** 入力の決まりに合わない時。どの欄かだけを残す（打った中身は書かない）。 */
	@ExceptionHandler
	void inputRefused(MethodArgumentNotValidException ex) throws MethodArgumentNotValidException {
		String fields = ex.getFieldErrors()
			.stream()
			.map(FieldError::getField)
			.distinct()
			.sorted()
			.collect(Collectors.joining(","));
		log.atWarn()
			.addKeyValue("event", "input_refused")
			.addKeyValue("fields", fields)
			.log("入力の決まりに合わない 欄={}", fields);
		// 同じ例外を投げ直すと、Spring がいつもどおりの 400 を返す
		throw ex;
	}

	private static long userId(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}

}
