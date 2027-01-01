package com.example.hinata.post;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.example.hinata.comment.CommentService;
import com.example.hinata.pin.PinMapper;
import com.example.hinata.post.PostController.Detail;
import com.example.hinata.post.PostMapper.Image;
import com.example.hinata.post.PostMapper.Row;
import com.example.hinata.stamp.Stamp;
import com.example.hinata.stamp.StampService;
import com.example.hinata.view.ViewMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 投稿と写真を、まとめて保存したり読んだりする役。 */
@Service
class PostService {

	private static final Logger log = LoggerFactory.getLogger(PostService.class);

	private final PostMapper posts;

	private final PhotoStorage storage;

	private final StampService stamps;

	private final CommentService comments;

	private final PinMapper pins;

	private final ViewMapper views;

	private final TransactionTemplate transaction;

	PostService(PostMapper posts, PhotoStorage storage, StampService stamps, CommentService comments, PinMapper pins,
			ViewMapper views, TransactionTemplate transaction) {
		this.posts = posts;
		this.storage = storage;
		this.stamps = stamps;
		this.comments = comments;
		this.pins = pins;
		this.views = views;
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
					String name = this.storage.newName();
					imageIds.add(this.posts.insertImage(row.id(), name, imageIds.size() + 1));
					// 書いている途中で失敗しても消せるように、書く前に覚える
					written.add(name);
					save(name, photo);
				}
				return Post.of(row, imageIds, Stamp.none(), 0, false, 0);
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
				this.storage.delete(name);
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

	/** 1 件と、そのコメント。無い時は null。 */
	Detail find(long viewerId, long id) {
		Row row = this.posts.find(viewerId, id);
		return (row == null) ? null
				: new Detail(complete(viewerId, List.of(row)).getFirst(), this.comments.findByPost(viewerId, id));
	}

	List<Post> findBefore(long viewerId, long before, int limit) {
		return complete(viewerId, this.posts.findBefore(viewerId, before, limit));
	}

	/** 料理名か感想に word が入っている投稿だけ。 */
	List<Post> findByWordBefore(long viewerId, String word, long before, int limit) {
		return complete(viewerId, this.posts.findByWordBefore(viewerId, word, before, limit));
	}

	/** authorId の人の投稿だけ。 */
	List<Post> findByAuthorBefore(long viewerId, long authorId, long before, int limit) {
		return complete(viewerId, this.posts.findByAuthorBefore(viewerId, authorId, before, limit));
	}

	/** 見ている人が保存した投稿だけ。 */
	List<Post> findPinnedBefore(long viewerId, long before, int limit) {
		return complete(viewerId, this.posts.findPinnedBefore(viewerId, before, limit));
	}

	/** 写真の番号、スタンプ、コメントの件数、見ている人が保存したか、見た人数を足す。どれも、投稿が何件でも 1 回の問い合わせで読む。 */
	private List<Post> complete(long viewerId, List<Row> rows) {
		if (rows.isEmpty()) {
			return List.of();
		}
		List<Long> ids = rows.stream().map(Row::id).toList();
		Map<Long, List<Long>> images = this.posts.findImages(ids)
			.stream()
			.collect(Collectors.groupingBy(Image::postId, Collectors.mapping(Image::id, Collectors.toList())));
		Map<Long, List<Stamp>> pressed = this.stamps.find(viewerId, ids);
		Map<Long, Long> counts = this.comments.count(ids);
		Set<Long> pinned = this.pins.findPinned(viewerId, ids);
		Map<Long, Long> viewed = this.views.count(ids);
		return rows.stream()
			.map(row -> Post.of(row, images.getOrDefault(row.id(), List.of()), pressed.get(row.id()),
					counts.getOrDefault(row.id(), 0L), pinned.contains(row.id()), viewed.getOrDefault(row.id(), 0L)))
			.toList();
	}

	private void save(String name, byte[] photo) {
		try {
			this.storage.save(name, photo);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private void delete(String name, RuntimeException cause) {
		try {
			this.storage.delete(name);
		}
		catch (IOException ex) {
			// 片付けに失敗しても、元の失敗を伝える。どの投稿にも付かない写真が残りうるので、名前を残す
			cause.addSuppressed(ex);
			log.atWarn()
				.addKeyValue("event", "photo_cleanup_failed")
				.addKeyValue("file", name)
				.log("保存に失敗した写真を片付けられなかった ファイル={}", name);
		}
	}

}
