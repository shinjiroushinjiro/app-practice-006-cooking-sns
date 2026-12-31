package com.example.hinata.post;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.example.hinata.post.PostMapper.Image;
import com.example.hinata.post.PostMapper.Row;
import com.example.hinata.stamp.Stamp;
import com.example.hinata.stamp.StampService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 投稿と写真を、まとめて保存したり読んだりする役。 */
@Service
class PostService {

	private static final Logger log = LoggerFactory.getLogger(PostService.class);

	private final PostMapper posts;

	private final PhotoFolder folder;

	private final StampService stamps;

	private final TransactionTemplate transaction;

	PostService(PostMapper posts, PhotoFolder folder, StampService stamps, TransactionTemplate transaction) {
		this.posts = posts;
		this.folder = folder;
		this.stamps = stamps;
		this.transaction = transaction;
	}

	/** 途中で失敗した時は、投稿の行も写真の行もファイルも残さない。 */
	Post create(long userId, PostRequest request, List<byte[]> photos) {
		List<String> written = new ArrayList<>();
		try {
			return this.transaction.execute(status -> {
				Row row = this.posts.insert(userId, request.dishName(), request.body());
				List<Long> imageIds = new ArrayList<>();
				for (byte[] photo : photos) {
					String name = this.folder.newName();
					imageIds.add(this.posts.insertImage(row.id(), name, imageIds.size() + 1));
					// 書いている途中で失敗しても消せるように、書く前に覚える
					written.add(name);
					save(name, photo);
				}
				return Post.of(row, imageIds, Stamp.none());
			});
		}
		catch (RuntimeException ex) {
			for (String name : written) {
				delete(name, ex);
			}
			throw ex;
		}
	}

	/** 本人の投稿の時だけ直す。直せなかった時は null。 */
	Post update(long id, long userId, PostRequest request) {
		Row row = this.posts.update(id, userId, request.dishName(), request.body());
		return (row == null) ? null : complete(userId, List.of(row)).getFirst();
	}

	/** 本人の投稿の時だけ、写真のファイルごと消す。消せなかった時は false。 */
	boolean delete(long id, long userId) {
		List<String> names = this.posts.findImagePaths(id);
		if (this.posts.delete(id, userId) == 0) {
			return false;
		}
		// ファイルは、行が消えてから消す。逆にすると、失敗した時に写真の出ない投稿が残る
		for (String name : names) {
			try {
				this.folder.delete(name);
			}
			catch (IOException ex) {
				// 投稿は消えているので、残りを続ける。例外の文にはフォルダーの場所が入るので、書かない
				log.atWarn()
					.addKeyValue("event", "photo_delete_failed")
					.addKeyValue("postId", id)
					.addKeyValue("file", name)
					.log("消した投稿の写真のファイルが残った 投稿={} ファイル={}", id, name);
			}
		}
		return true;
	}

	boolean exists(long id) {
		return this.posts.exists(id);
	}

	List<Post> findBefore(long viewerId, long before, int limit) {
		return complete(viewerId, this.posts.findBefore(viewerId, before, limit));
	}

	/** authorId の人の投稿だけ。 */
	List<Post> findByAuthorBefore(long viewerId, long authorId, long before, int limit) {
		return complete(viewerId, this.posts.findByAuthorBefore(viewerId, authorId, before, limit));
	}

	/** 写真の番号とスタンプを足す。どちらも、投稿が何件でも 1 回の問い合わせで読む。 */
	private List<Post> complete(long viewerId, List<Row> rows) {
		if (rows.isEmpty()) {
			return List.of();
		}
		List<Long> ids = rows.stream().map(Row::id).toList();
		Map<Long, List<Long>> images = this.posts.findImages(ids)
			.stream()
			.collect(Collectors.groupingBy(Image::postId, Collectors.mapping(Image::id, Collectors.toList())));
		Map<Long, List<Stamp>> pressed = this.stamps.find(viewerId, ids);
		return rows.stream()
			.map(row -> Post.of(row, images.getOrDefault(row.id(), List.of()), pressed.get(row.id())))
			.toList();
	}

	private void save(String name, byte[] photo) {
		try {
			this.folder.save(name, photo);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private void delete(String name, RuntimeException cause) {
		try {
			this.folder.delete(name);
		}
		catch (IOException ex) {
			// 片付けに失敗しても、元の失敗を伝える
			cause.addSuppressed(ex);
		}
	}

}
