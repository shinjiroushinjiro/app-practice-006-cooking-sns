package com.example.hinata.post;

import java.time.OffsetDateTime;
import java.util.List;

import com.example.hinata.post.PostMapper.Row;

/** 返事の 1 件。imageIds は写真の番号で、並ぶ順。 */
record Post(long id, String authorName, String dishName, String body, OffsetDateTime createdAt, boolean mine,
		List<Long> imageIds) {

	static Post of(Row row, List<Long> imageIds) {
		return new Post(row.id(), row.authorName(), row.dishName(), row.body(), row.createdAt(), row.mine(), imageIds);
	}

	@Override
	public String toString() {
		return "Post[id=" + this.id + "]";
	}

}
