package com.example.hinata.auth;

import java.util.Locale;
import java.util.UUID;

import com.example.hinata.auth.LoginRefusedException.Reason;
import com.example.hinata.auth.UserMapper.LoginUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** ID とパスワードを確かめて、2 つの token を出す役。5 回続けて間違えたら 15 分断る。 */
@Service
public class LoginService {

	private static final Logger log = LoggerFactory.getLogger(LoginService.class);

	private static final int MAX_FAILURES = 5;

	private final UserMapper users;

	private final PasswordEncoder passwordEncoder;

	private final AccessTokenService accessTokens;

	private final RefreshTokenService refreshTokens;

	/** 存在しない ID の時にも同じ手間をかけるための hash。返事の速さから ID の有無を知られにくくする。 */
	private final String dummyHash;

	public LoginService(UserMapper users, PasswordEncoder passwordEncoder, AccessTokenService accessTokens,
			RefreshTokenService refreshTokens) {
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.accessTokens = accessTokens;
		this.refreshTokens = refreshTokens;
		this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
	}

	/**
	 * 利用者の行を lock してから確かめる。同時にたくさん送られても、1 件ずつ数えるため。
	 * 断る時も、間違えた回数は保存する（noRollbackFor）。
	 */
	@Transactional(noRollbackFor = LoginRefusedException.class)
	public LoggedIn login(LoginRequest request) {
		LoginUser user = users.findForLogin(request.loginId().toLowerCase(Locale.ROOT));
		if (user == null) {
			passwordEncoder.matches(request.password(), dummyHash);
			log.atWarn().addKeyValue("event", "login_failed").log("ログインを断った");
			throw new LoginRefusedException(Reason.LOGIN_FAILED);
		}
		if (user.locked()) {
			logRefused("login_while_locked", user.id());
			throw new LoginRefusedException(Reason.ACCOUNT_LOCKED);
		}
		if (!passwordEncoder.matches(request.password(), user.passwordHash())) {
			recordFailure(user);
			throw new LoginRefusedException(Reason.LOGIN_FAILED);
		}
		// パスワードが合っている時だけ、停止中と伝える
		if (user.suspended()) {
			logRefused("login_while_suspended", user.id());
			throw new LoginRefusedException(Reason.ACCOUNT_SUSPENDED);
		}
		users.resetFailures(user.id());
		return new LoggedIn(user.id(), accessTokens.create(user.id()), refreshTokens.issue(user.id()));
	}

	private void logRefused(String event, long userId) {
		log.atWarn().addKeyValue("event", event).addKeyValue("userId", userId).log("ログインを断った 番号={}", userId);
	}

	private void recordFailure(LoginUser user) {
		// lockout が終わった後は、1 回目から数え直す
		int failures = (user.lockEnded() ? 0 : user.failedCount()) + 1;
		boolean lock = failures >= MAX_FAILURES;
		users.saveFailures(user.id(), failures, lock);
		log.atWarn()
			.addKeyValue("event", "login_failed")
			.addKeyValue("userId", user.id())
			.log("ログインを断った 番号={}", user.id());
		if (lock) {
			log.atWarn()
				.addKeyValue("event", "account_locked")
				.addKeyValue("userId", user.id())
				.log("ログインを一時停止した 番号={}", user.id());
		}
	}

	/** ログインできた人の番号と token。文字にした時は token を隠す。 */
	public record LoggedIn(long userId, String accessToken, String refreshToken) {

		@Override
		public String toString() {
			return "LoggedIn[userId=" + userId + ", token=(隠した)]";
		}

	}

}
