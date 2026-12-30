package com.example.hinata.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseCookie;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * refresh token（30 日ログインを保つ JWT）を作り、確かめる役。
 * 使えるかどうかは、DB の記録（hash）で決める。記録に無い物は、中身が何であっても断る。
 */
@Service
public class RefreshTokenService {

	/** access token と区別する claim。AuthConfig は、これが付いた JWT を access token として認めない。 */
	static final String USE_CLAIM = "use";

	static final String USE_REFRESH = "refresh";

	static final String COOKIE_NAME = "refresh_token";

	private static final Duration VALID_FOR = Duration.ofDays(30);

	private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

	private final JwtEncoder encoder;

	private final RefreshTokenMapper tokens;

	public RefreshTokenService(JwtEncoder encoder, RefreshTokenMapper tokens) {
		this.encoder = encoder;
		this.tokens = tokens;
	}

	/** 作って記録し、ブラウザーに渡す token を返す。 */
	public String issue(long userId) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(Long.toString(userId))
			.issuedAt(now)
			.expiresAt(now.plus(VALID_FOR))
			// 同じ秒にログインしても、別の token になるようにする
			.id(UUID.randomUUID().toString())
			.claim(USE_CLAIM, USE_REFRESH)
			.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
		tokens.insert(userId, hash(token));
		return token;
	}

	/** 使える token なら利用者の番号、使えなければ null。 */
	public Long userIdOf(String token) {
		return (token == null) ? null : tokens.findUsableUserId(hash(token));
	}

	/** この token だけを使えなくする（ほかの端末は、そのまま）。 */
	public void revoke(String token) {
		if (token == null) {
			return;
		}
		Long userId = tokens.revoke(hash(token));
		if (userId != null) {
			log.atInfo().addKeyValue("event", "logout").addKeyValue("userId", userId).log("ログアウトした 番号={}", userId);
		}
	}

	/** token を入れる Cookie。JavaScript から読めず、外のサイトからのリクエストには付かない。 */
	static ResponseCookie cookie(String token) {
		return cookie(token, VALID_FOR);
	}

	/** ブラウザーの中の Cookie を消す指示。 */
	static ResponseCookie expiredCookie() {
		return cookie("", Duration.ZERO);
	}

	private static ResponseCookie cookie(String value, Duration maxAge) {
		return ResponseCookie.from(COOKIE_NAME, value)
			.httpOnly(true)
			.secure(true)
			.sameSite("Strict")
			.path("/api/auth")
			.maxAge(maxAge)
			.build();
	}

	private static String hash(String token) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
