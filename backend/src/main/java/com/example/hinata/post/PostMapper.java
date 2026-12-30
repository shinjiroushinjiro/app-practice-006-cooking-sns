package com.example.hinata.post;

import java.time.OffsetDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 投稿の表に読み書きする役。名前は join で一緒に読む（1 件ごとに問い合わせない）。 */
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
	Post insert(long userId, String dishName, String body);

	/** before より番号の小さい投稿を、新しい順に。mine は、見ている人（viewerId）の投稿かどうか。 */
	@Select("""
			select p.id, u.name, p.dish_name, p.body, p.created_at, p.user_id = #{viewerId} as mine
			from posts p
			join users u on u.id = p.user_id
			where p.id < #{before}
			order by p.id desc
			limit #{limit}
			""")
	List<Post> findBefore(long viewerId, long before, int limit);

	/** 返事の 1 件。項目の順は、上の SQL の列の順と同じにする。 */
	record Post(long id, String authorName, String dishName, String body, OffsetDateTime createdAt, boolean mine) {

		@Override
		public String toString() {
			return "Post[id=" + id + "]";
		}

	}

}
