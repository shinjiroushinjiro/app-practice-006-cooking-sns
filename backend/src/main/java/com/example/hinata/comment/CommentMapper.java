package com.example.hinata.comment;

import java.util.List;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** コメントの表に読み書きする役。 */
@Mapper
public interface CommentMapper {

	/**
	 * コメントを足して返す。投稿が無い時は、何も足さず null。
	 * for key share で、足し終わるまで投稿が消されないようにする（同時に消されると、足す所で失敗するため）。
	 */
	@Select(value = """
			with target as (
				select id from posts where id = #{postId} for key share
			), added as (
				insert into comments (post_id, user_id, body)
				select id, #{userId}, #{body} from target
				returning id, user_id, body, created_at
			)
			select a.id, a.user_id, u.name, a.body, a.created_at, true as mine
			from added a
			join users u on u.id = a.user_id
			""", affectData = true)
	Comment insert(long postId, long userId, String body);

	/** その投稿のコメントを、古い順に全部。 */
	@Select("""
			select c.id, c.user_id, u.name, c.body, c.created_at, c.user_id = #{viewerId} as mine
			from comments c
			join users u on u.id = c.user_id
			where c.post_id = #{postId}
			order by c.id
			""")
	List<Comment> findByPost(long viewerId, long postId);

	/** 書いた本人（userId）のコメントの時だけ消し、消した件数を返す。 */
	@Delete("delete from comments where id = #{id} and user_id = #{userId}")
	int delete(long id, long userId);

	@Select("select exists (select 1 from comments where id = #{id})")
	boolean exists(long id);

	/** 投稿ごとの件数を、何件分でも 1 回で数える。コメントの無い投稿の行は無い。 */
	@Select("""
			<script>
			select post_id, count(*) as count
			from comments
			where post_id in
			<foreach collection="postIds" item="postId" open="(" separator="," close=")">#{postId}</foreach>
			group by post_id
			</script>
			""")
	List<Count> count(List<Long> postIds);

	/** 数えた 1 行。項目の順は、上の SQL の列の順と同じにする。 */
	record Count(long postId, long count) {
	}

}
