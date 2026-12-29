package com.example.hinata.auth;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 利用者の表に読み書きする役。 */
@Mapper
public interface UserMapper {

	/**
	 * 利用者を足して、付いた番号を返す。同じログイン ID の人がもういる時は、足さずに null を返す。
	 * 調べてから足すと、同時に登録した 2 人が両方通りうるので、DB に 1 回で決めてもらう。
	 */
	@Select(value = """
			insert into users (login_id, password_hash, name)
			values (#{loginId}, #{passwordHash}, #{name})
			on conflict (login_id) do nothing
			returning id
			""", affectData = true)
	Long insertIfAbsent(String loginId, String passwordHash, String name);

}
