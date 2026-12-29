package com.example.hinata.common;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * API の入口の確認役。このアプリの画面以外（ほかのサイト）からの呼び出しを、中に入れずに断る。
 * ここを通る返事には、断った時も失敗した時も、守りの指示（ヘッダー）を付ける。
 * 壊れた住所や TRACE など、サーバー（Tomcat）がここより前で断る物には付かない。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1) // 記録係（RequestLogFilter）のすぐ内側
public class ExternalCallFilter extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(ExternalCallFilter.class);

	private final Set<String> allowedHosts;

	private final Set<String> allowedOrigins;

	public ExternalCallFilter(@Value("${app.allowed-hosts}") Set<String> allowedHosts,
			@Value("${app.allowed-origins}") Set<String> allowedOrigins) {
		this.allowedHosts = allowedHosts;
		this.allowedOrigins = allowedOrigins;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		addSecurityHeaders(response);
		if (isAllowedHost(request) && isAllowedOrigin(request) && isAllowedFetchSite(request)) {
			chain.doFilter(request, response);
			return;
		}
		// 断った理由は、相手には教えず、ログにだけ残す（送られてきた名前や住所は書かない）
		String reason = isAllowedHost(request) ? "呼び出し元" : "宛先";
		log.atWarn()
			.addKeyValue("event", "external_call_refused")
			.addKeyValue("reason", reason)
			.log("外のサイトからの呼び出しを断った 理由={}", reason);
		response.setStatus(HttpServletResponse.SC_FORBIDDEN);
	}

	private void addSecurityHeaders(HttpServletResponse response) {
		response.setHeader("X-Content-Type-Options", "nosniff");
		response.setHeader("X-Frame-Options", "DENY");
		response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
		response.setHeader("Referrer-Policy", "no-referrer");
		response.setHeader("Cache-Control", "no-store");
	}

	/** 宛先の名前。悪いサイトが、自分の名前の行き先をこのパソコンに変えて呼ぶ方法を防ぐ。 */
	private boolean isAllowedHost(HttpServletRequest request) {
		return allowedHosts.contains(request.getServerName().toLowerCase(Locale.ROOT));
	}

	/** 呼び出し元の画面。ブラウザーが付けた時だけ確かめる（付かない呼び出しは、次の確認で見る）。 */
	private boolean isAllowedOrigin(HttpServletRequest request) {
		String origin = request.getHeader("Origin");
		return origin == null || allowedOrigins.contains(origin);
	}

	/** ブラウザーが付ける「どこからの呼び出しか」。same-origin は同じ画面、none は住所を直接開いた時。 */
	private boolean isAllowedFetchSite(HttpServletRequest request) {
		String site = request.getHeader("Sec-Fetch-Site");
		return site == null || site.equals("same-origin") || site.equals("none");
	}

}
