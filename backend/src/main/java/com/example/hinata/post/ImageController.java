package com.example.hinata.post;

import java.io.IOException;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 投稿の写真を返す窓口。ログインした人だけが使える。 */
@RestController
class ImageController {

	private final PostMapper posts;

	private final PhotoStorage storage;

	ImageController(PostMapper posts, PhotoStorage storage) {
		this.posts = posts;
		this.storage = storage;
	}

	@GetMapping("/api/images/{id}")
	ResponseEntity<byte[]> image(@PathVariable long id) throws IOException {
		String name = posts.findImagePath(id);
		byte[] bytes = (name == null) ? null : storage.read(name);
		if (bytes == null) {
			return ResponseEntity.notFound().build();
		}
		return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).body(bytes);
	}

}
