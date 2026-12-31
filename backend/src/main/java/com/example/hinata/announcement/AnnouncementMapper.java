package com.example.hinata.announcement;

import java.time.LocalDate;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** お知らせの表に読み書きする役。today には、日本の今日の日付を渡す。 */
@Mapper
public interface AnnouncementMapper {

	/** 書いて返す。書く人（userId）に先生の印が無い時は、何も足さず null。 */
	@Select(value = """
			insert into announcements (user_id, body, pinned_until)
			select id, #{body}, #{pinnedUntil}::date from users
			where id = #{userId} and is_teacher
			returning id, body, created_at, pinned_until
			""", affectData = true)
	Announcement insert(long userId, String body, LocalDate pinnedUntil);

	/** 固定中の物を、新しい順に全部。 */
	@Select("""
			select id, body, created_at, pinned_until from announcements
			where pinned_until >= #{today}
			order by id desc
			""")
	List<Announcement> findPinned(LocalDate today);

	/** 固定していない物と、固定の日付が過ぎた物を、新しい順に。before より前の番号だけ。 */
	@Select("""
			select id, body, created_at, pinned_until from announcements
			where id < #{before} and (pinned_until is null or pinned_until < #{today})
			order by id desc
			limit #{limit}
			""")
	List<Announcement> findBefore(LocalDate today, long before, int limit);

}
