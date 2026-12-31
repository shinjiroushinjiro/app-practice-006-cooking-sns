package com.example.hinata.user;

import com.example.hinata.user.ProfileMapper.Profile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 自分のことを読む・直す役。id には、access token の番号だけを渡す。 */
@Mapper
public interface MeMapper {

	/** いない人なら null。 */
	@Select("select id, name, bio, is_teacher from users where id = #{id}")
	Me find(long id);

	/** その人の名前と一言だけを直して返す。いない人なら null。 */
	@Select(value = """
			update users set name = #{name}, bio = #{bio}
			where id = #{id}
			returning id, name, bio
			""", affectData = true)
	Profile update(long id, String name, String bio);

	/**
	 * 本人にだけ返す形。isTeacher は、画面が「お知らせを書く」を出すかを決めるためだけに使う（書けるかは、書く時に DB で確かめる）。
	 * 項目の順は、SQL の列の順と同じにする。
	 */
	record Me(long id, String name, String bio, boolean isTeacher) {

		/** うっかり記録に書いても中身が出ないように、番号だけにする。 */
		@Override
		public String toString() {
			return "Me[id=" + id + "]";
		}

	}

}
