package com.example.hinata.comment;

import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** コメントを書く・消す窓口。書いた人は、access token の番号で決める。読むのは、投稿の詳細（PostController）と一緒。 */
@RestController
public class CommentController {

	private static final Logger log = LoggerFactory.getLogger(CommentController.class);

	private final CommentMapper comments;

	CommentController(CommentMapper comments) {
		this.comments = comments;
	}

	@PostMapping(path = "/api/posts/{id}/comments", consumes = MediaType.APPLICATION_JSON_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	Comment create(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody CommentRequest request) {
		Comment comment = this.comments.insert(id, userId(jwt), request.body());
		if (comment == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return comment;
	}

	/** 消せるのは、コメントを書いた本人だけ（投稿を書いた人でも消せない）。元には戻せない。 */
	@DeleteMapping("/api/comments/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		long userId = userId(jwt);
		if (this.comments.delete(id, userId) == 0) {
			throw refused(id, userId);
		}
		log.atInfo()
			.addKeyValue("event", "comment_deleted")
			.addKeyValue("userId", userId)
			.addKeyValue("commentId", id)
			.log("コメントを消した 番号={} コメント={}", userId, id);
	}

	/** 消せなかった理由。無いコメントなら 404、他人のコメントなら記録に残して 403。 */
	private ResponseStatusException refused(long id, long userId) {
		if (!this.comments.exists(id)) {
			return new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		log.atWarn()
			.addKeyValue("event", "comment_delete_refused")
			.addKeyValue("userId", userId)
			.addKeyValue("commentId", id)
			.log("他人のコメントを消そうとしたので断った 番号={} コメント={}", userId, id);
		return new ResponseStatusException(HttpStatus.FORBIDDEN);
	}

	/** 入力の決まりに合わない時。欄の名前だけを残す（打った中身は書かない）。 */
	@ExceptionHandler
	void inputRefused(MethodArgumentNotValidException ex) throws MethodArgumentNotValidException {
		log.atWarn()
			.addKeyValue("event", "input_refused")
			.addKeyValue("fields", "body")
			.log("入力の決まりに合わない 欄=body");
		// 同じ例外を投げ直すと、Spring がいつもどおりの 400 を返す
		throw ex;
	}

	private static long userId(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}

}
