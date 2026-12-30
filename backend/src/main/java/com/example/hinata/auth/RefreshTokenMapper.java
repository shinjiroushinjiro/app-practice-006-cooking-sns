package com.example.hinata.auth;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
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

}
