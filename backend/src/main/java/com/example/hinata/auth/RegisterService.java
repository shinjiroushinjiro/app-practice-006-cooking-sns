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

	public RegisterService(InviteCodeService inviteCodes, UserMapper users, PasswordEncoder passwordEncoder,
			AccessTokenService accessTokens) {
		this.inviteCodes = inviteCodes;
		this.users = users;
		this.passwordEncoder = passwordEncoder;
		this.accessTokens = accessTokens;
	}

	/** 登録して、すぐに使える短い札を返す。札を作れなかった時は、登録も無かったことにする。 */
	@Transactional
	public Registered register(RegisterRequest request) {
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
		return new Registered(userId, accessTokens.create(userId));
	}

	/** 登録できた人の番号と、短い札。うっかり記録に書いても札が出ないように、文字にした時は隠す。 */
	public record Registered(long userId, String accessToken) {

		@Override
		public String toString() {
			return "Registered[userId=" + userId + ", accessToken=(隠した)]";
		}

	}

}
