package com.example.hinata.auth;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 期限が切れた refresh token の記録を消す役。消さないと、ログインのたびに増え続ける。 */
@Component
class RefreshTokenCleaner {

	private static final Logger log = LoggerFactory.getLogger(RefreshTokenCleaner.class);

	private static final long ONE_DAY_MINUTES = 24 * 60;

	private final RefreshTokenMapper tokens;

	RefreshTokenCleaner(RefreshTokenMapper tokens) {
		this.tokens = tokens;
	}

	/** 起動の 30 分後と、その後は 1 日ごとに動く。API が止まっている間は動かず、次に起動した後でまとめて消す。 */
	@Scheduled(initialDelay = 30, fixedDelay = ONE_DAY_MINUTES, timeUnit = TimeUnit.MINUTES)
	void clean() {
		try {
			int count = this.tokens.deleteExpired();
			log.atInfo()
				.addKeyValue("event", "refresh_tokens_cleaned")
				.addKeyValue("count", count)
				.log("期限が切れた refresh token の記録を消した 件数={}", count);
		}
		catch (RuntimeException ex) {
			// ここで受け取らないと、Spring が例外の文をログに書く。消せなかった分は、次の回で消える
			String type = NestedExceptionUtils.getMostSpecificCause(ex).getClass().getName();
			log.atError()
				.addKeyValue("event", "refresh_tokens_clean_failed")
				.addKeyValue("errorType", type)
				.log("期限が切れた refresh token の記録を消せなかった 種類={}", type);
		}
	}

}
