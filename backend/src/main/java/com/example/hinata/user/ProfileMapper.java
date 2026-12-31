package com.example.hinata.user;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 会員のだれにでも見せる分だけを読む役。ログイン ID・パスワード・先生や停止中の印は読まない。 */
@Mapper
public interface ProfileMapper {

	/** いない人なら null。 */
	@Select("select id, name, bio from users where id = #{id}")
	Profile find(long id);

	/** 返事の形。項目の順は、SQL の列の順（MeMapper も）と同じにする。 */
	record Profile(long id, String name, String bio) {

		/** うっかり記録に書いても中身が出ないように、番号だけにする。 */
		@Override
		public String toString() {
			return "Profile[id=" + id + "]";
		}

	}

}
