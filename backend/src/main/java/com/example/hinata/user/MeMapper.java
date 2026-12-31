package com.example.hinata.user;

import com.example.hinata.user.ProfileMapper.Profile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 自分の名前と一言を直す役。id には、access token の番号だけを渡す。 */
@Mapper
public interface MeMapper {

	/** その人の名前と一言だけを直して返す。いない人なら null。 */
	@Select(value = """
			update users set name = #{name}, bio = #{bio}
			where id = #{id}
			returning id, name, bio
			""", affectData = true)
	Profile update(long id, String name, String bio);

}
