package com.example.hinata.post;

import java.util.List;
import java.util.stream.Collectors;

import com.example.hinata.post.PostMapper.Post;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 投稿と一覧の窓口。ログインした人だけが使える。投稿した人は、access token の番号で決める。 */
@RestController
public class PostController {

	private static final Logger log = LoggerFactory.getLogger(PostController.class);

	private static final int PAGE_SIZE = 10;

	private final PostMapper posts;

	public PostController(PostMapper posts) {
		this.posts = posts;
	}

	@PostMapping("/api/posts")
	ResponseEntity<Post> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PostRequest request) {
		Post post = posts.insert(userId(jwt), request.dishName(), request.body());
		return ResponseEntity.status(HttpStatus.CREATED).body(post);
	}

	/** 新しい順に 10 件。続きは、最後に受け取った投稿の番号を before に入れて頼む。 */
	@GetMapping("/api/posts")
	Page list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) Long before) {
		// 続きがあるかを知るために、1 件多く読む
		List<Post> found = posts.findBefore(userId(jwt), (before == null) ? Long.MAX_VALUE : before, PAGE_SIZE + 1);
		boolean hasMore = found.size() > PAGE_SIZE;
		return new Page(hasMore ? found.subList(0, PAGE_SIZE) : found, hasMore);
	}

	/** 入力の決まりに合わない時。どの欄かだけを残す（打った中身は書かない）。 */
	@ExceptionHandler
	void inputRefused(MethodArgumentNotValidException ex) throws MethodArgumentNotValidException {
		String fields = ex.getFieldErrors()
			.stream()
			.map(FieldError::getField)
			.distinct()
			.sorted()
			.collect(Collectors.joining(","));
		log.atWarn()
			.addKeyValue("event", "input_refused")
			.addKeyValue("fields", fields)
			.log("入力の決まりに合わない 欄={}", fields);
		// 同じ例外を投げ直すと、Spring がいつもどおりの 400 を返す
		throw ex;
	}

	private static long userId(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}

	record Page(List<Post> posts, boolean hasMore) {
	}

}
