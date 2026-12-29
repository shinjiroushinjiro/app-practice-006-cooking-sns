package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 札を作る鍵の確認。弱い鍵や、見本のままの値では動かさない。 */
class AuthConfigTests {

	private final AuthConfig config = new AuthConfig();

	@Test
	void 十分に長い鍵は使える() {
		String key = Base64.getEncoder().encodeToString(new byte[32]);

		assertThat(config.tokenKey(key).getEncoded()).hasSize(32);
	}

	/** 2 つ目は .env.example の見本の値、3 つ目は 31 バイトの鍵。 */
	@ParameterizedTest
	@ValueSource(strings = { "", "replace-me", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==" })
	void 使えない鍵は中身を書かずに断る(String key) {
		assertThatThrownBy(() -> config.tokenKey(key)).isInstanceOf(IllegalStateException.class)
			.hasMessage("札を作る鍵 TOKEN_KEY が使えません。作り方は .env.example にあります")
			.hasNoCause();
	}

}
