package com.example.hinata.auth;

import java.time.Duration;
import java.util.Base64;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** パスワードを元に戻せない形にする部品と、札を作る・確かめる部品の用意。 */
@Configuration(proxyBeanMethods = false)
public class AuthConfig {

	private static final int MIN_KEY_BYTES = 32;

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	/** 札を作る鍵。使えない鍵の時は、起動を止める。知らせの文に、鍵の中身は書かない。 */
	@Bean
	SecretKey tokenKey(@Value("${app.token-key}") String base64) {
		byte[] key;
		try {
			key = Base64.getDecoder().decode(base64);
		}
		catch (IllegalArgumentException ex) {
			key = new byte[0]; // 形の違う鍵も、短い鍵と同じ知らせで止める
		}
		if (key.length < MIN_KEY_BYTES) {
			throw new IllegalStateException("札を作る鍵 TOKEN_KEY が使えません。作り方は .env.example にあります");
		}
		return new SecretKeySpec(key, "HmacSHA256");
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey tokenKey) {
		return new NimbusJwtEncoder(new ImmutableSecret<>(tokenKey));
	}

	@Bean
	JwtDecoder jwtDecoder(SecretKey tokenKey) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(tokenKey).macAlgorithm(MacAlgorithm.HS256).build();
		// 部品の初めの設定は、期限の後も 1 分通す。作る側も確かめる側も同じサーバーなので、15 分ちょうどで切る
		// refresh token も同じ鍵で署名するので、access token の代わりに使われないように断る
		OAuth2TokenValidator<Jwt> notRefresh = jwt -> RefreshTokenService.USE_REFRESH
			.equals(jwt.getClaimAsString(RefreshTokenService.USE_CLAIM))
					? OAuth2TokenValidatorResult.failure(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN))
					: OAuth2TokenValidatorResult.success();
		decoder.setJwtValidator(
				new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(Duration.ZERO), notRefresh));
		return decoder;
	}

}
