package com.example.hinata.auth;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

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

	/** ログインを確かめる間、この人の行を lock する（for update）。時刻は DB の時計で比べる。 */
	@Select("""
			select id, password_hash, failed_count,
				coalesce(locked_until > now(), false) as locked,
				coalesce(locked_until <= now(), false) as lock_ended,
				is_suspended
			from users
			where login_id = #{loginId}
			for update
			""")
	LoginUser findForLogin(String loginId);

	@Update("""
			update users
			set failed_count = #{failures},
				locked_until = case when #{lock} then now() + interval '15 minutes' end
			where id = #{id}
			""")
	void saveFailures(long id, int failures, boolean lock);

	@Update("update users set failed_count = 0, locked_until = null where id = #{id}")
	void resetFailures(long id);

	record LoginUser(long id, String passwordHash, int failedCount, boolean locked, boolean lockEnded,
			boolean suspended) {

		@Override
		public String toString() {
			return "LoginUser[id=" + id + "]";
		}

	}

}
