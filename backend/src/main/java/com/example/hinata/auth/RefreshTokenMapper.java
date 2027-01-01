package com.example.hinata.auth;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

/** refresh token の記録に読み書きする役。 */
@Mapper
public interface RefreshTokenMapper {

	@Insert("""
			insert into refresh_tokens (user_id, token_hash, expires_at)
			values (#{userId}, #{tokenHash}, now() + interval '30 days')
			""")
	void insert(long userId, String tokenHash);

	/** 使える記録なら利用者の番号を返す。期限切れ、無効、停止中の人の物は null。 */
	@Select("""
			select r.user_id
			from refresh_tokens r
			join users u on u.id = r.user_id
			where r.token_hash = #{tokenHash}
				and r.revoked_at is null
				and r.expires_at > now()
				and not u.is_suspended
			""")
	Long findUsableUserId(String tokenHash);

	/** 記録を無効にして、利用者の番号を返す。記録が無いか、すでに無効なら null。 */
	// 書き換える SQL なので、前の結果を覚えておく仕組み（cache）を使わせない
	@Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
	@Select("""
			update refresh_tokens
			set revoked_at = now()
			where token_hash = #{tokenHash}
				and revoked_at is null
			returning user_id
			""")
	Long revoke(String tokenHash);

	/** 期限が切れた記録だけを、全員の分まとめて消し、件数を返す。期限内の物は、無効でも残す。 */
	@Delete("delete from refresh_tokens where expires_at <= now()")
	int deleteExpired();

}
