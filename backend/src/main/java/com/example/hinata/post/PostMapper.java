package com.example.hinata.post;

import java.time.OffsetDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 投稿と写真の表に読み書きする役。名前は join で一緒に読む（1 件ごとに問い合わせない）。 */
@Mapper
public interface PostMapper {

	/** 投稿を足して、一覧と同じ形で返す。 */
	@Select(value = """
			with added as (
				insert into posts (user_id, dish_name, body)
				values (#{userId}, #{dishName}, #{body})
				returning id, user_id, dish_name, body, created_at
			)
			select a.id, u.name, a.dish_name, a.body, a.created_at, true as mine
			from added a
			join users u on u.id = a.user_id
			""", affectData = true)
	Row insert(long userId, String dishName, String body);

	/** before より番号の小さい投稿を、新しい順に。mine は、見ている人（viewerId）の投稿かどうか。 */
	@Select("""
			select p.id, u.name, p.dish_name, p.body, p.created_at, p.user_id = #{viewerId} as mine
			from posts p
			join users u on u.id = p.user_id
			where p.id < #{before}
			order by p.id desc
			limit #{limit}
			""")
	List<Row> findBefore(long viewerId, long before, int limit);

	/** authorId の人の投稿だけを、同じ順に。 */
	@Select("""
			select p.id, u.name, p.dish_name, p.body, p.created_at, p.user_id = #{viewerId} as mine
			from posts p
			join users u on u.id = p.user_id
			where p.user_id = #{authorId} and p.id < #{before}
			order by p.id desc
			limit #{limit}
			""")
	List<Row> findByAuthorBefore(long viewerId, long authorId, long before, int limit);

	/** 写真の行を足して、番号を返す。 */
	@Select(value = """
			insert into post_images (post_id, path, position)
			values (#{postId}, #{path}, #{position})
			returning id
			""", affectData = true)
	long insertImage(long postId, String path, int position);

	/** 何件分でも 1 回で読む。 */
	@Select("""
			<script>
			select id, post_id from post_images
			where post_id in
			<foreach collection="postIds" item="postId" open="(" separator="," close=")">#{postId}</foreach>
			order by post_id, position
			</script>
			""")
	List<Image> findImages(List<Long> postIds);

	@Select("select path from post_images where id = #{id}")
	String findImagePath(long id);

	/** 投稿の 1 行。項目の順は、上の SQL の列の順と同じにする。 */
	record Row(long id, String authorName, String dishName, String body, OffsetDateTime createdAt, boolean mine) {

		@Override
		public String toString() {
			return "Row[id=" + id + "]";
		}

	}

	record Image(long id, long postId) {
	}

}
