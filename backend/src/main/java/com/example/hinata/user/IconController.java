package com.example.hinata.user;

import java.io.IOException;
import java.util.List;

import com.example.hinata.post.PhotoConverter;
import com.example.hinata.post.PhotoStorage;
import com.example.hinata.user.IconMapper.Icon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

/** アイコン画像の窓口。見るのは会員のだれの分でも、替えるのは access token の本人の分だけ。 */
@RestController
public class IconController {

	private static final Logger log = LoggerFactory.getLogger(IconController.class);

	private final IconMapper icons;

	private final IconService service;

	private final PhotoConverter converter;

	private final PhotoStorage storage;

	IconController(IconMapper icons, IconService service, PhotoConverter converter, PhotoStorage storage) {
		this.icons = icons;
		this.service = service;
		this.converter = converter;
		this.storage = storage;
	}

	/** いない人は 404、選んでいない人とファイルが無い時は 204（画面は、猫の絵を出す）。 */
	@GetMapping("/api/users/{id}/icon")
	ResponseEntity<byte[]> icon(@PathVariable long id) throws IOException {
		Icon icon = this.icons.find(id);
		if (icon == null) {
			return ResponseEntity.notFound().build();
		}
		byte[] bytes = (icon.path() == null) ? null : this.storage.read(icon.path());
		if (bytes == null) {
			return ResponseEntity.noContent().build();
		}
		return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).body(bytes);
	}

	/** 写真 1 枚（icon）だけを受け取る。前のアイコンは消えて、元には戻せない。 */
	@PutMapping(path = "/api/me/icon", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void replace(@AuthenticationPrincipal Jwt jwt, MultipartHttpServletRequest form) throws IOException {
		List<MultipartFile> files = form.getFiles("icon");
		byte[] photo = (files.size() == 1) ? this.converter.toJpeg(files.getFirst()) : null;
		if (photo == null) {
			log.atWarn()
				.addKeyValue("event", "input_refused")
				.addKeyValue("fields", "icon")
				.log("入力の決まりに合わない 欄={}", "icon");
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		this.service.replace(Long.parseLong(jwt.getSubject()), photo);
	}

}
