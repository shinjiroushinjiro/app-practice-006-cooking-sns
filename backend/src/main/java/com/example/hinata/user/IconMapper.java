package com.example.hinata.user;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** アイコンのファイルの名前を読み書きする役。名前は、画面には返さない。 */
@Mapper
public interface IconMapper {

	/** いない人なら null。選んでいない人は path が null。 */
	@Select("select id, icon_path from users where id = #{id}")
	Icon find(long id);

	/**
	 * その人の分だけを替えて、替える直前の名前を返す。いない人なら null。
	 * 読むのと替えるのを 1 つの SQL で行うので、同時に 2 つ替えても、前の名前を取り違えない。
	 */
	@Select(value = """
			update users set icon_path = #{path}
			where id = #{id}
			returning new.id, old.icon_path
			""", affectData = true)
	Icon replace(long id, String path);

	record Icon(long userId, String path) {
	}

}
