package com.example.hinata.post;

import java.time.OffsetDateTime;
import java.util.List;

import com.example.hinata.post.PostMapper.Row;
import com.example.hinata.stamp.Stamp;

/** 返事の 1 件。imageIds は写真の番号で、並ぶ順。stamps はいつも 3 種類で、並ぶ順。 */
record Post(long id, long authorId, String authorName, String dishName, String body, OffsetDateTime createdAt,
		boolean mine, List<Long> imageIds, List<Stamp> stamps, long commentCount) {

	static Post of(Row row, List<Long> imageIds, List<Stamp> stamps, long commentCount) {
		return new Post(row.id(), row.authorId(), row.authorName(), row.dishName(), row.body(), row.createdAt(),
				row.mine(), imageIds, stamps, commentCount);
	}

	@Override
	public String toString() {
		return "Post[id=" + this.id + "]";
	}

}
