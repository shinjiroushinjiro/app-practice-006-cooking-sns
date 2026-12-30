package com.example.hinata.auth;

import java.util.Locale;

import com.example.hinata.auth.RegisterRefusedException.Reason;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 招待コードを確かめて、利用者を登録する役。 */
@Service
public class RegisterService {

	private final InviteCodeService inviteCodes;

	private final UserMapper users;

	private final PasswordEncoder passwordEncoder;

	private final AccessTokenService accessTokens;

	private final RefreshTokenService refreshTokens;

	public RegisterService(InviteCodeService inviteCodes, UserMapper users, PasswordEncoder passwordEncoder,
			AccessTokenService accessTokens, RefreshTokenService refreshTokens) {
		this.inviteCodes = inviteCodes;
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.accessTokens = accessTokens;
		this.refreshTokens = refreshTokens;
	}

	/** 登録して、すぐに使える 2 つの token を返す。作れなかった時は、登録も無かったことにする。 */
	@Transactional
	public RegisteredSession register(RegisterRequest request) {
		// 招待コードを先に確かめる。コードを持たない人に、だれの ID があるかを教えないため
		if (!inviteCodes.isUsable(request.inviteCode())) {
			throw new RegisterRefusedException(Reason.INVITE_CODE_UNUSABLE);
		}
		// 大文字と小文字は同じ ID とみなすので、小文字にそろえて保存する
		String loginId = request.loginId().toLowerCase(Locale.ROOT);
		Long userId = users.insertIfAbsent(loginId, passwordEncoder.encode(request.password()), request.name());
		if (userId == null) {
			throw new RegisterRefusedException(Reason.LOGIN_ID_TAKEN);
		}
		Registered registered = new Registered(userId, accessTokens.create(userId));
		return new RegisteredSession(registered, refreshTokens.issue(userId));
	}

	public record RegisteredSession(Registered registered, String refreshToken) {

		@Override
		public String toString() {
			return "RegisteredSession[" + registered + ", refreshToken=(隠した)]";
		}

	}

	/** 登録できた人の番号と、短い札。うっかり記録に書いても札が出ないように、文字にした時は隠す。 */
	public record Registered(long userId, String accessToken) {

		@Override
		public String toString() {
			return "Registered[userId=" + userId + ", accessToken=(隠した)]";
		}

	}

}
