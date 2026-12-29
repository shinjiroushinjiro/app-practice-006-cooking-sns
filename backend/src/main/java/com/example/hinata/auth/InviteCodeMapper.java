package com.example.hinata.auth;

import java.time.OffsetDateTime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 招待コードの表に読み書きする役。 */
@Mapper
public interface InviteCodeMapper {

	/** 書き込みを 1 人ずつにする。先に作っている人が終わるまで待つ（読むだけの人は待たない）。 */
	@Update("lock table invite_codes in share row exclusive mode")
	void lock();

	/** まだ使えるコードを、全部、今から使えなくする。 */
	@Update("update invite_codes set expires_at = #{now} where expires_at > #{now}")
	void expireAll(OffsetDateTime now);

	@Insert("""
			insert into invite_codes (code_hash, created_at, expires_at)
			values (#{codeHash}, #{createdAt}, #{expiresAt})
			""")
	void insert(String codeHash, OffsetDateTime createdAt, OffsetDateTime expiresAt);

	/** 期限ちょうどの時刻からは、使えない。 */
	@Select("select exists (select 1 from invite_codes where code_hash = #{codeHash} and expires_at > #{now})")
	boolean existsUsable(String codeHash, OffsetDateTime now);

}
