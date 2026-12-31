package com.example.hinata.stamp;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.example.hinata.stamp.StampMapper.Row;
import org.springframework.stereotype.Service;

/** スタンプを、投稿ごとに 3 種類そろえて読む役。 */
@Service
public class StampService {

	private final StampMapper stamps;

	StampService(StampMapper stamps) {
		this.stamps = stamps;
	}

	/** 投稿の番号ごとのスタンプ。だれも押していない種類も、0 で入れる。投稿が何件でも、1 回の問い合わせで読む。 */
	public Map<Long, List<Stamp>> find(long viewerId, List<Long> postIds) {
		Map<Long, Map<String, Stamp>> counted = new HashMap<>();
		for (Row row : this.stamps.count(viewerId, postIds)) {
			counted.computeIfAbsent(row.postId(), id -> new HashMap<>())
				.put(row.kind(), new Stamp(row.kind(), row.count(), row.pressed()));
		}
		Map<Long, List<Stamp>> found = new HashMap<>();
		for (long postId : postIds) {
			Map<String, Stamp> pressed = counted.getOrDefault(postId, Map.of());
			found.put(postId, Stamp.none().stream().map(none -> pressed.getOrDefault(none.kind(), none)).toList());
		}
		return found;
	}

	/** 押した状態にして、今のスタンプを返す。投稿が無い時は null。 */
	List<Stamp> press(long postId, long userId, String kind) {
		this.stamps.insert(postId, userId, kind);
		return current(postId, userId);
	}

	/** 押していない状態にして、今のスタンプを返す。投稿が無い時は null。 */
	List<Stamp> cancel(long postId, long userId, String kind) {
		this.stamps.delete(postId, userId, kind);
		return current(postId, userId);
	}

	private List<Stamp> current(long postId, long userId) {
		return this.stamps.postExists(postId) ? find(userId, List.of(postId)).get(postId) : null;
	}

}
