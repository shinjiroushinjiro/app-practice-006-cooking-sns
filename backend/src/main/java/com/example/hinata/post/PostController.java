package com.example.hinata.post;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import com.example.hinata.comment.Comment;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

/** 投稿と一覧の窓口。ログインした人だけが使える。投稿した人は、access token の番号で決める。 */
@RestController
public class PostController {

	private static final Logger log = LoggerFactory.getLogger(PostController.class);

	private static final int PAGE_SIZE = 10;

	private static final int MAX_PHOTOS = 4;

	/** 探す言葉の文字数の上限（料理名と同じ）。絵文字 1 つは 1 文字。 */
	private static final int MAX_WORD = 50;

	private final PostService posts;

	private final PhotoConverter converter;

	PostController(PostService posts, PhotoConverter converter) {
		this.posts = posts;
		this.converter = converter;
	}

	/** 文字（dishName・body）と写真（photos を 1〜4 個）を、一度に受け取る。 */
	@PostMapping(path = "/api/posts", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	ResponseEntity<Post> create(@AuthenticationPrincipal Jwt jwt, @Valid @ModelAttribute PostRequest request,
			MultipartHttpServletRequest form) throws IOException {
		Post post = posts.create(userId(jwt), request, convert(form.getFiles("photos")));
		return ResponseEntity.status(HttpStatus.CREATED).body(post);
	}

	/** 料理名と感想を直す。直せるのは本人だけ（写真は替えられない）。 */
	@PutMapping(path = "/api/posts/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
	Post update(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @Valid @RequestBody PostRequest request) {
		Post post = posts.update(id, userId(jwt), request);
		if (post != null) {
			return post;
		}
		throw refused(id, userId(jwt), "post_edit_refused", "他人の投稿を直そうとしたので断った 番号={} 投稿={}");
	}

	/** 写真ごと消す。消せるのは本人だけ。元には戻せない。 */
	@DeleteMapping("/api/posts/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		if (!posts.delete(id, userId(jwt))) {
			throw refused(id, userId(jwt), "post_delete_refused", "他人の投稿を消そうとしたので断った 番号={} 投稿={}");
		}
		log.atInfo()
			.addKeyValue("event", "post_deleted")
			.addKeyValue("userId", userId(jwt))
			.addKeyValue("postId", id)
			.log("投稿を消した 番号={} 投稿={}", userId(jwt), id);
	}

	/** 直す・消すができなかった理由。無い投稿なら 404、他人の投稿なら記録に残して 403。 */
	private ResponseStatusException refused(long id, long userId, String event, String message) {
		if (!posts.exists(id)) {
			return new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		log.atWarn()
			.addKeyValue("event", event)
			.addKeyValue("userId", userId)
			.addKeyValue("postId", id)
			.log(message, userId, id);
		return new ResponseStatusException(HttpStatus.FORBIDDEN);
	}

	/** 1 件と、そのコメント（古い順に全部）。 */
	@GetMapping("/api/posts/{id}")
	Detail detail(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
		Detail detail = posts.find(userId(jwt), id);
		if (detail == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return detail;
	}

	/**
	 * 新しい順に 10 件。続きは、最後に受け取った投稿の番号を before に入れて頼む。
	 * q（探す言葉）があれば、料理名か感想に入っている投稿だけ。空や空白だけなら、全部。
	 */
	@GetMapping("/api/posts")
	Page list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) Long before,
			@RequestParam(defaultValue = "") String q) {
		String word = q.strip();
		if (word.isEmpty()) {
			return page(posts.findBefore(userId(jwt), orNewest(before), PAGE_SIZE + 1));
		}
		// 番号 0 の文字は、DB に渡すと失敗する
		if (word.codePointCount(0, word.length()) > MAX_WORD || word.indexOf('\0') >= 0) {
			logRefused("q");
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		return page(posts.findByWordBefore(userId(jwt), word, orNewest(before), PAGE_SIZE + 1));
	}

	/** id の人の投稿だけ。形と読み方は上と同じ。いない人なら空の一覧。 */
	@GetMapping("/api/users/{id}/posts")
	Page listByAuthor(@AuthenticationPrincipal Jwt jwt, @PathVariable long id,
			@RequestParam(required = false) Long before) {
		return page(posts.findByAuthorBefore(userId(jwt), id, orNewest(before), PAGE_SIZE + 1));
	}

	/** 本人が保存した投稿だけ。形と読み方は上と同じ。ほかの人の分を見る窓口は無い。 */
	@GetMapping("/api/me/pins")
	Page listPinned(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) Long before) {
		return page(posts.findPinnedBefore(userId(jwt), orNewest(before), PAGE_SIZE + 1));
	}

	private static long orNewest(Long before) {
		return (before == null) ? Long.MAX_VALUE : before;
	}

	/** 続きがあるかを知るために、1 件多く読んだ物を受け取る。 */
	private static Page page(List<Post> found) {
		boolean hasMore = found.size() > PAGE_SIZE;
		return new Page(hasMore ? found.subList(0, PAGE_SIZE) : found, hasMore);
	}

	/** 保存する前に全部を確かめる。1 枚でも使えない時は、全部断る。 */
	private List<byte[]> convert(List<MultipartFile> files) throws IOException {
		if (files.isEmpty() || files.size() > MAX_PHOTOS) {
			throw refusedPhotos();
		}
		List<byte[]> photos = new ArrayList<>();
		for (MultipartFile file : files) {
			byte[] photo = converter.toJpeg(file);
			if (photo == null) {
				throw refusedPhotos();
			}
			photos.add(photo);
		}
		return photos;
	}

	/** 入力の決まりに合わない時。どの欄かだけを残す（打った中身は書かない）。 */
	@ExceptionHandler
	void inputRefused(MethodArgumentNotValidException ex) throws MethodArgumentNotValidException {
		logRefused(ex.getFieldErrors()
			.stream()
			.map(FieldError::getField)
			.distinct()
			.sorted()
			.collect(Collectors.joining(",")));
		// 同じ例外を投げ直すと、Spring がいつもどおりの 400 を返す
		throw ex;
	}

	private static ResponseStatusException refusedPhotos() {
		logRefused("photos");
		return new ResponseStatusException(HttpStatus.BAD_REQUEST);
	}

	private static void logRefused(String fields) {
		log.atWarn()
			.addKeyValue("event", "input_refused")
			.addKeyValue("fields", fields)
			.log("入力の決まりに合わない 欄={}", fields);
	}

	private static long userId(Jwt jwt) {
		return Long.parseLong(jwt.getSubject());
	}

	record Page(List<Post> posts, boolean hasMore) {
	}

	record Detail(Post post, List<Comment> comments) {
	}

}
