package com.example.hinata.post;

import java.time.OffsetDateTime;
import java.util.List;

import com.example.hinata.post.PostMapper.Row;
import com.example.hinata.stamp.Stamp;

/**
 * 返事の 1 件。imageIds は写真の番号で、並ぶ順。stamps はいつも 3 種類で、並ぶ順。
 * pinned は、見ている人が保存したか。だれが・何人が保存したかは、ほかの人に見せないので入れない。
 */
record Post(long id, long authorId, String authorName, String dishName, String body, OffsetDateTime createdAt,
		boolean mine, List<Long> imageIds, List<Stamp> stamps, long commentCount, boolean pinned) {

	static Post of(Row row, List<Long> imageIds, List<Stamp> stamps, long commentCount, boolean pinned) {
		return new Post(row.id(), row.authorId(), row.authorName(), row.dishName(), row.body(), row.createdAt(),
				row.mine(), imageIds, stamps, commentCount, pinned);
	}

	@Override
	public String toString() {
		return "Post[id=" + this.id + "]";
	}

}
