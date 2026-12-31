package com.example.hinata.common;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 送られてくる本文の大きさの確認役。大きすぎる物を、読み込む前に断る。
 * ログインしていない人も呼べる窓口があるので、大きな本文で API を重くされるのを防ぐ。
 * 断った記録は、一番外側の記録係（RequestLogFilter）が「結果=413」などの 1 行で残す。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2) // 外のサイトを断る確認役（ExternalCallFilter）のすぐ内側
public class BodySizeFilter extends OncePerRequestFilter {

	/** 文字だけの窓口には十分な大きさ。 */
	private static final long MAX_BYTES = 16 * 1024;

	/** 投稿する窓口だけの上限。5MB の写真 4 枚と、文字と区切りの分。 */
	private static final long MAX_POST_BYTES = 4 * 5 * 1024 * 1024 + 64 * 1024;

	/** アイコンを替える窓口だけの上限。5MB の写真 1 枚と、区切りの分。 */
	private static final long MAX_ICON_BYTES = 5 * 1024 * 1024 + 64 * 1024;

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		long max = switch (request.getMethod() + " " + request.getRequestURI()) {
			case "POST /api/posts" -> MAX_POST_BYTES;
			case "PUT /api/me/icon" -> MAX_ICON_BYTES;
			default -> MAX_BYTES;
		};
		if (request.getContentLengthLong() > max) {
			response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
			return;
		}
		// 大きさを名乗らずに少しずつ送る形。読み終わるまで大きさが分からないので断る（画面は使わない）
		if (request.getHeader(HttpHeaders.TRANSFER_ENCODING) != null) {
			response.setStatus(HttpServletResponse.SC_LENGTH_REQUIRED);
			return;
		}
		chain.doFilter(request, response);
	}

}
