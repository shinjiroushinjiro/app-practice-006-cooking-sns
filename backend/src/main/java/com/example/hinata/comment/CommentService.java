package com.example.hinata.comment;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.example.hinata.comment.CommentMapper.Count;
import org.springframework.stereotype.Service;

/** 投稿の側に、コメントと件数を渡す役。 */
@Service
public class CommentService {

	private final CommentMapper comments;

	CommentService(CommentMapper comments) {
		this.comments = comments;
	}

	/** その投稿のコメントを、古い順に全部。 */
	public List<Comment> findByPost(long viewerId, long postId) {
		return this.comments.findByPost(viewerId, postId);
	}

	/** 投稿の番号ごとの件数。コメントの無い投稿は入らない。 */
	public Map<Long, Long> count(List<Long> postIds) {
		return this.comments.count(postIds).stream().collect(Collectors.toMap(Count::postId, Count::count));
	}

}
