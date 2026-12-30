package com.example.hinata.user;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 自分のことを読む役。ログイン ID とパスワードは読まない。 */
@Mapper
public interface MeMapper {

	@Select("select id, name from users where id = #{id}")
	Me find(long id);

	record Me(long id, String name) {

		@Override
		public String toString() {
			return "Me[id=" + id + "]";
		}

	}

}
