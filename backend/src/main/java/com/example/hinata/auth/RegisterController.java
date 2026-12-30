package com.example.hinata.auth;

import java.util.Locale;
import java.util.stream.Collectors;

import com.example.hinata.auth.RegisterRefusedException.Reason;
import com.example.hinata.auth.RegisterService.Registered;
import com.example.hinata.auth.RegisterService.RegisteredSession;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 登録の窓口。ログインしていない人も使える（SecurityConfig で開けている）。 */
@RestController
public class RegisterController {

	private static final Logger log = LoggerFactory.getLogger(RegisterController.class);

	private final RegisterService service;

	public RegisterController(RegisterService service) {
		this.service = service;
	}

	@PostMapping("/api/auth/register")
	ResponseEntity<RegisterResponse> register(@Valid @RequestBody RegisterRequest request) {
		RegisteredSession session = service.register(request);
		Registered registered = session.registered();
		log.atInfo()
			.addKeyValue("event", "user_registered")
			.addKeyValue("userId", registered.userId())
			.log("利用者を登録した 番号={}", registered.userId());
		return ResponseEntity.status(HttpStatus.CREATED)
			.header(HttpHeaders.SET_COOKIE, RefreshTokenService.cookie(session.refreshToken()).toString())
			.body(new RegisterResponse(registered.accessToken()));
	}

	@ExceptionHandler
	ResponseEntity<RefusedResponse> refused(RegisterRefusedException ex) {
		HttpStatus status = HttpStatus.CONFLICT;
		if (ex.reason() == Reason.INVITE_CODE_UNUSABLE) {
			status = HttpStatus.BAD_REQUEST;
			log.atWarn().addKeyValue("event", "invite_code_refused").log("使えない招待コードでの登録を断った");
		}
		return ResponseEntity.status(status).body(new RefusedResponse(ex.reason().name().toLowerCase(Locale.ROOT)));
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

	record RegisterResponse(String accessToken) {

		@Override
		public String toString() {
			return "RegisterResponse[accessToken=(隠した)]";
		}

	}

	record RefusedResponse(String reason) {
	}

}
