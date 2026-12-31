package com.example.hinata.announcement;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Collectors;

import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** お知らせの窓口。見るのは会員、書くのは先生だけ。書いた人は、access token の番号で決める。 */
@RestController
public class AnnouncementController {

	private static final Logger log = LoggerFactory.getLogger(AnnouncementController.class);

	private static final int PAGE_SIZE = 10;

	/** 固定する日付は、日本の日付で数える。 */
	private static final ZoneId JAPAN = ZoneId.of("Asia/Tokyo");

	private final AnnouncementMapper announcements;

	private final Clock clock;

	AnnouncementController(AnnouncementMapper announcements, Clock clock) {
		this.announcements = announcements;
		this.clock = clock;
	}

	/** 固定中の物は、件数に入れず、いつも全部返す。ほかは before より前の番号を 10 件。 */
	@GetMapping("/api/announcements")
	News news(@RequestParam(required = false) Long before) {
		LocalDate today = today();
		List<Announcement> found = this.announcements.findBefore(today, (before == null) ? Long.MAX_VALUE : before,
				PAGE_SIZE + 1);
		boolean hasMore = found.size() > PAGE_SIZE;
		return new News(this.announcements.findPinned(today), hasMore ? found.subList(0, PAGE_SIZE) : found, hasMore);
	}

	/** 先生の印は、書くたびに DB で確かめる（印を外したら、その時から書けない）。 */
	@PostMapping(path = "/api/announcements", consumes = MediaType.APPLICATION_JSON_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	Announcement create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AnnouncementRequest request) {
		long userId = Long.parseLong(jwt.getSubject());
		Announcement created = this.announcements.insert(userId, request.body(), dateOf(request.pinnedUntil()));
		if (created == null) {
			log.atWarn()
				.addKeyValue("event", "announcement_refused")
				.addKeyValue("userId", userId)
				.log("先生ではない人がお知らせを書こうとしたので断った 番号={}", userId);
			throw new ResponseStatusException(HttpStatus.FORBIDDEN);
		}
		return created;
	}

	/** 固定しない時は null。無い日付（2 月 30 日など）と、過ぎた日付は断る。 */
	private LocalDate dateOf(String pinnedUntil) {
		if (pinnedUntil == null) {
			return null;
		}
		try {
			LocalDate date = LocalDate.parse(pinnedUntil);
			if (!date.isBefore(today())) {
				return date;
			}
		}
		catch (DateTimeException ex) {
			// 下で、過ぎた日付と同じように断る
		}
		logInputRefused("pinnedUntil");
		throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
	}

	private LocalDate today() {
		return LocalDate.ofInstant(this.clock.instant(), JAPAN);
	}

	/** 入力の決まりに合わない時。どの欄かだけを残す（打った中身は書かない）。 */
	@ExceptionHandler
	void inputRefused(MethodArgumentNotValidException ex) throws MethodArgumentNotValidException {
		logInputRefused(ex.getFieldErrors()
			.stream()
			.map(FieldError::getField)
			.distinct()
			.sorted()
			.collect(Collectors.joining(",")));
		// 同じ例外を投げ直すと、Spring がいつもどおりの 400 を返す
		throw ex;
	}

	private static void logInputRefused(String fields) {
		log.atWarn()
			.addKeyValue("event", "input_refused")
			.addKeyValue("fields", fields)
			.log("入力の決まりに合わない 欄={}", fields);
	}

	/** 返事の形。hasMore は、announcements に続きがあるか。 */
	record News(List<Announcement> pinned, List<Announcement> announcements, boolean hasMore) {
	}

}
