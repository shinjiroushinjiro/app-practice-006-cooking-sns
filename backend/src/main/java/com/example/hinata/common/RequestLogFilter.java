package com.example.hinata.common;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.boot.webmvc.error.ErrorAttributes;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * API の記録係。呼び出し 1 回につき 1 行残す。一番外側に置き、断った呼び出しも失敗も記録する。
 * 実際の住所・検索した言葉・送られた中身・例外の文は、秘密や個人の情報が入りうるので残さない。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLogFilter extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(RequestLogFilter.class);

	private static final String REQUEST_ID = "requestId";

	/** ログインした人の番号を入れる、呼び出しの属性の名前（UserIdForLog が入れる）。 */
	static final String USER_ID = "com.example.hinata.userId";

	private static final String OWN_PACKAGE = "com.example.hinata.";

	private static final int MAX_CAUSES = 5;

	private static final Set<String> KNOWN_METHODS = Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");

	private final ErrorAttributes errorAttributes;

	public RequestLogFilter(ErrorAttributes errorAttributes) {
		this.errorAttributes = errorAttributes;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		long start = System.nanoTime();
		// 同じ呼び出しの行をつなぐ番号。外から送られた番号は使わない
		MDC.put(REQUEST_ID, UUID.randomUUID().toString().substring(0, 8));
		Throwable thrown = null;
		try {
			chain.doFilter(request, response);
		}
		catch (Throwable ex) {
			thrown = ex;
			throw ex;
		}
		finally {
			try {
				record(request, response, thrown, (System.nanoTime() - start) / 1_000_000);
			}
			finally {
				MDC.remove(REQUEST_ID);
			}
		}
	}

	private void record(HttpServletRequest request, HttpServletResponse response, Throwable thrown, long durationMs) {
		// 例外がここまで来た時は、この後でサーバーが 500 を返す
		int status = (thrown != null && !response.isCommitted()) ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR
				: response.getStatus();
		Throwable failure = thrown;
		if (failure == null && status >= HttpServletResponse.SC_INTERNAL_SERVER_ERROR) {
			failure = errorAttributes.getError(new ServletWebRequest(request));
		}
		if (failure != null) {
			// Spring がどの失敗にも外側に付ける包み紙は、手がかりにならないので外す
			boolean wrapped = failure instanceof ServletException && failure.getCause() != null;
			recordFailure(wrapped ? failure.getCause() : failure);
		}
		String method = KNOWN_METHODS.contains(request.getMethod()) ? request.getMethod() : "OTHER";
		String route = route(request);
		LoggingEventBuilder line = log.atInfo()
			.addKeyValue("event", "request")
			.addKeyValue("method", method)
			.addKeyValue("route", route)
			.addKeyValue("status", status)
			.addKeyValue("durationMs", durationMs);
		Object userId = request.getAttribute(USER_ID);
		String who = "";
		if (userId != null) {
			line = line.addKeyValue("userId", userId);
			who = " 番号=" + userId;
		}
		line.log("呼び出し 方法={} 窓口={} 結果={} 時間={}ms{}", method, route, status, durationMs, who);
	}

	/** 例外の文は書かず、種類と起きた場所だけを残す。 */
	private void recordFailure(Throwable failure) {
		String type = types(failure);
		String place = place(failure);
		log.atError()
			.addKeyValue("event", "failure")
			.addKeyValue("errorType", type)
			.addKeyValue("errorPlace", place)
			.log("失敗 種類={} 場所={}", type, place);
	}

	/** 窓口の型（/api/posts/{id} など）。実際の住所は残さない。窓口が無い時と、中に入る前に断った時は「なし」。 */
	private String route(HttpServletRequest request) {
		Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
		return (pattern == null || pattern.equals("/**")) ? "なし" : pattern.toString();
	}

	/** 例外の種類を、外側から元の原因の順に並べる。 */
	private String types(Throwable failure) {
		StringBuilder types = new StringBuilder(failure.getClass().getName());
		Throwable cause = failure.getCause();
		for (int i = 1; cause != null && i < MAX_CAUSES; i++) {
			types.append(" <- ").append(cause.getClass().getName());
			cause = cause.getCause();
		}
		return types.toString();
	}

	/** 元の原因に近い順に、このアプリのコードの場所を探す。無ければ、元の原因が起きた場所。 */
	private String place(Throwable failure) {
		String own = null;
		StackTraceElement first = null;
		Throwable current = failure;
		for (int i = 0; current != null && i < MAX_CAUSES; i++) {
			StackTraceElement[] trace = current.getStackTrace();
			if (trace.length > 0) {
				first = trace[0];
			}
			for (StackTraceElement element : trace) {
				if (element.getClassName().startsWith(OWN_PACKAGE) && !isFilter(element) && !isGenerated(element)) {
					own = format(element);
					break;
				}
			}
			current = current.getCause();
		}
		if (own != null) {
			return own;
		}
		return (first != null) ? format(first) : "不明";
	}

	/** 入口の確認役と記録係は、どの呼び出しも通るので、起きた場所の手がかりにならない。 */
	private boolean isFilter(StackTraceElement element) {
		return element.getClassName().equals(RequestLogFilter.class.getName())
				|| element.getClassName().equals(ExternalCallFilter.class.getName())
				|| element.getClassName().equals(BodySizeFilter.class.getName());
	}

	/** Spring が自動で作るクラス（名前に $$ が入る）。ファイルが無く、行番号も -1 になるので、手がかりにならない。 */
	private boolean isGenerated(StackTraceElement element) {
		return element.getClassName().contains("$$");
	}

	private String format(StackTraceElement element) {
		return element.getClassName() + "." + element.getMethodName() + ":" + element.getLineNumber();
	}

}
