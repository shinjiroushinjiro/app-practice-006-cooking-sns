package com.example.hinata.view;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 投稿を見た人の表に読み書きする役。だれが見たかを読む SQL は作らない。 */
@Mapper
public interface ViewMapper {

	/**
	 * 見たことにする。もう見ている時、自分の投稿、投稿が無い時は何もしない。
	 * for key share で、足し終わるまで投稿が消されないようにする（同時に消されると、足す所で失敗するため）。
	 */
	@Insert("""
			insert into post_views (post_id, user_id)
			select id, #{userId} from posts where id = #{postId} and user_id <> #{userId} for key share
			on conflict do nothing
			""")
	void insert(long postId, long userId);

	@Select("select exists (select 1 from posts where id = #{postId})")
	boolean postExists(long postId);

	/** 投稿の番号と、見た人数。何件分でも 1 回で数える。0 人の投稿は入らない。 */
	default Map<Long, Long> count(List<Long> postIds) {
		return countRows(postIds).stream().collect(Collectors.toMap(Row::postId, Row::count));
	}

	@Select("""
			<script>
			select post_id, count(*) as count from post_views
			where post_id in
			<foreach collection="postIds" item="postId" open="(" separator="," close=")">#{postId}</foreach>
			group by post_id
			</script>
			""")
	List<Row> countRows(List<Long> postIds);

	/** 数えた 1 行。項目の順は、上の SQL の列の順と同じにする。 */
	record Row(long postId, long count) {
	}

}
