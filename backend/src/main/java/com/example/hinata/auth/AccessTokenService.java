package com.example.hinata.auth;

import java.time.Duration;
import java.time.Instant;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * 短い札（ログインした人を見分ける印）を作る役。15 分で使えなくなる。
 * 札の中身はだれでも読めるので、利用者の番号と時刻だけを入れる。
 */
@Service
public class AccessTokenService {

	private static final Duration VALID_FOR = Duration.ofMinutes(15);

	private final JwtEncoder encoder;

	public AccessTokenService(JwtEncoder encoder) {
		this.encoder = encoder;
	}

	public String create(long userId) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(Long.toString(userId))
			.issuedAt(now)
			.expiresAt(now.plus(VALID_FOR))
			.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

}
