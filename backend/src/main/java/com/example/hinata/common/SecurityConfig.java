package com.example.hinata.common;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

/**
 * ログインの確認役。札（ログインした人を見分ける印）を確かめ、ログインしていない人は 401 で断る。
 * だれでも使ってよい窓口（登録・ログインなど）は、作る時に、ここで 1 つずつ開ける。
 * 断った記録は、一番外側の記録係（RequestLogFilter）が「結果=401」の 1 行で残す。
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	@Bean
	SecurityFilterChain apiSecurity(HttpSecurity http) {
		// 札が無い時も、偽物や期限切れの時も、同じ返事にする（どこが違うかを教えない）
		AuthenticationEntryPoint refuse = (request, response, ex) -> {
			response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		};
		return http
			.authorizeHttpRequests(requests -> requests
				// 失敗した時に、サーバーが中でエラーの返事を作る動き。閉じると、500 や 404 が 401 に化ける
				.dispatcherTypeMatchers(DispatcherType.ERROR)
				.permitAll()
				.requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login", "/api/auth/refresh",
						"/api/auth/logout")
				.permitAll()
				.anyRequest()
				.authenticated())
			.oauth2ResourceServer(server -> server.authenticationEntryPoint(refuse).jwt(Customizer.withDefaults()))
			.exceptionHandling(errors -> errors.authenticationEntryPoint(refuse))
			// ログインは札で確かめるので、サーバーに「ログイン中」の記録（セッション）を作らない
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			// 外のサイトからの書き込みは、ExternalCallFilter が先に断る
			.csrf(AbstractHttpConfigurer::disable)
			// 部品が自動で作る窓口（/logout）は使わない
			.logout(AbstractHttpConfigurer::disable)
			.build();
	}

}
