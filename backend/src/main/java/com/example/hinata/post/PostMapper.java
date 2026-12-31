package com.example.hinata.post;

import java.time.OffsetDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Delete;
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
			select a.id, a.user_id, u.name, a.dish_name, a.body, a.created_at, true as mine
			from added a
			join users u on u.id = a.user_id
			""", affectData = true)
	Row insert(long userId, String dishName, String body);

	/** 本人（userId）の投稿の時だけ直して、一覧と同じ形で返す。他人の投稿や、無い投稿なら何も変えず null。 */
	@Select(value = """
			with changed as (
				update posts set dish_name = #{dishName}, body = #{body}, updated_at = now()
				where id = #{id} and user_id = #{userId}
				returning id, user_id, dish_name, body, created_at
			)
			select c.id, c.user_id, u.name, c.dish_name, c.body, c.created_at, true as mine
			from changed c
			join users u on u.id = c.user_id
			""", affectData = true)
	Row update(long id, long userId, String dishName, String body);

	/** 本人（userId）の投稿の時だけ消し、消した件数を返す。写真の行は、表の決まり（on delete cascade）で一緒に消える。 */
	@Delete("delete from posts where id = #{id} and user_id = #{userId}")
	int delete(long id, long userId);

	@Select("select exists (select 1 from posts where id = #{id})")
	boolean exists(long id);

	/** 1 件だけ。無い時は null。 */
	@Select("""
			select p.id, p.user_id, u.name, p.dish_name, p.body, p.created_at, p.user_id = #{viewerId} as mine
			from posts p
			join users u on u.id = p.user_id
			where p.id = #{id}
			""")
	Row find(long viewerId, long id);

	/** before より番号の小さい投稿を、新しい順に。mine は、見ている人（viewerId）の投稿かどうか。 */
	@Select("""
			select p.id, p.user_id, u.name, p.dish_name, p.body, p.created_at, p.user_id = #{viewerId} as mine
			from posts p
			join users u on u.id = p.user_id
			where p.id < #{before}
			order by p.id desc
			limit #{limit}
			""")
	List<Row> findBefore(long viewerId, long before, int limit);

	/**
	 * 料理名か感想に word が入っている投稿だけを、同じ順に。大文字と小文字、全角と半角は同じとみなす。
	 * like を使わないので、「%」や「_」も、ただの文字として探す。
	 */
	@Select("""
			select p.id, p.user_id, u.name, p.dish_name, p.body, p.created_at, p.user_id = #{viewerId} as mine
			from posts p
			join users u on u.id = p.user_id
			cross join lower(normalize(#{word}, NFKC)) as w(word)
			where p.id < #{before}
			and (position(w.word in lower(normalize(p.dish_name, NFKC))) > 0
				or position(w.word in lower(normalize(p.body, NFKC))) > 0)
			order by p.id desc
			limit #{limit}
			""")
	List<Row> findByWordBefore(long viewerId, String word, long before, int limit);

	/** authorId の人の投稿だけを、同じ順に。 */
	@Select("""
			select p.id, p.user_id, u.name, p.dish_name, p.body, p.created_at, p.user_id = #{viewerId} as mine
			from posts p
			join users u on u.id = p.user_id
			where p.user_id = #{authorId} and p.id < #{before}
			order by p.id desc
			limit #{limit}
			""")
	List<Row> findByAuthorBefore(long viewerId, long authorId, long before, int limit);

	/** 見ている人が保存した投稿だけを、同じ順に（保存した順ではない）。 */
	@Select("""
			select p.id, p.user_id, u.name, p.dish_name, p.body, p.created_at, p.user_id = #{viewerId} as mine
			from pins n
			join posts p on p.id = n.post_id
			join users u on u.id = p.user_id
			where n.user_id = #{viewerId} and n.post_id < #{before}
			order by n.post_id desc
			limit #{limit}
			""")
	List<Row> findPinnedBefore(long viewerId, long before, int limit);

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

	/** その投稿の写真の、全部のファイル名。 */
	@Select("select path from post_images where post_id = #{postId}")
	List<String> findImagePaths(long postId);

	/** 投稿の 1 行。項目の順は、上の SQL の列の順と同じにする。 */
	record Row(long id, long authorId, String authorName, String dishName, String body, OffsetDateTime createdAt,
			boolean mine) {

		@Override
		public String toString() {
			return "Row[id=" + id + "]";
		}

	}

	record Image(long id, long postId) {
	}

}
