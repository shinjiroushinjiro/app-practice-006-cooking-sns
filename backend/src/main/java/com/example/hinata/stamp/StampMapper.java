package com.example.hinata.stamp;

import java.util.List;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** スタンプの表に読み書きする役。 */
@Mapper
public interface StampMapper {

	/**
	 * 押した状態にする。もう押している時や、投稿が無い時は何もしない。
	 * for key share で、足し終わるまで投稿が消されないようにする（同時に消されると、足す所で失敗するため）。
	 */
	@Insert("""
			insert into stamps (post_id, user_id, kind)
			select id, #{userId}, #{kind} from posts where id = #{postId} for key share
			on conflict do nothing
			""")
	void insert(long postId, long userId, String kind);

	/** 押していない状態にする。消すのは、その人の分だけ。 */
	@Delete("delete from stamps where post_id = #{postId} and user_id = #{userId} and kind = #{kind}")
	void delete(long postId, long userId, String kind);

	@Select("select exists (select 1 from posts where id = #{postId})")
	boolean postExists(long postId);

	/** 何件分でも 1 回で数える。だれも押していない種類の行は無い。 */
	@Select("""
			<script>
			select post_id, kind, count(*) as count, bool_or(user_id = #{viewerId}) as pressed
			from stamps
			where post_id in
			<foreach collection="postIds" item="postId" open="(" separator="," close=")">#{postId}</foreach>
			group by post_id, kind
			</script>
			""")
	List<Row> count(long viewerId, List<Long> postIds);

	/** 数えた 1 行。項目の順は、上の SQL の列の順と同じにする。 */
	record Row(long postId, String kind, long count, boolean pressed) {
	}

}
