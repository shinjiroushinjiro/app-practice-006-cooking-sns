package com.example.hinata.pin;

import java.util.List;
import java.util.Set;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 保存（ピン止め）の表に読み書きする役。どの SQL も、本人（userId・viewerId）の行だけを扱う。 */
@Mapper
public interface PinMapper {

	/**
	 * 保存した状態にする。もう保存している時や、投稿が無い時は何もしない。
	 * for key share で、足し終わるまで投稿が消されないようにする（同時に消されると、足す所で失敗するため）。
	 */
	@Insert("""
			insert into pins (user_id, post_id)
			select #{userId}, id from posts where id = #{postId} for key share
			on conflict do nothing
			""")
	void insert(long postId, long userId);

	/** 保存していない状態にする。消すのは、その人の分だけ。 */
	@Delete("delete from pins where post_id = #{postId} and user_id = #{userId}")
	void delete(long postId, long userId);

	@Select("select exists (select 1 from posts where id = #{postId})")
	boolean postExists(long postId);

	/** postIds のうち、見ている人が保存した投稿の番号。何件分でも 1 回で読む。 */
	@Select("""
			<script>
			select post_id from pins
			where user_id = #{viewerId} and post_id in
			<foreach collection="postIds" item="postId" open="(" separator="," close=")">#{postId}</foreach>
			</script>
			""")
	Set<Long> findPinned(long viewerId, List<Long> postIds);

}
