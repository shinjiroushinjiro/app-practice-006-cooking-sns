package com.example.hinata.stamp;

import java.util.List;

/** 1 つの投稿の、スタンプ 1 種類分。pressed は、見ている人が押しているか。 */
public record Stamp(String kind, long count, boolean pressed) {

	/** 応援・いいね・おいしそう。画面に並べる順。 */
	static final List<String> KINDS = List.of("cheer", "like", "yummy");

	/** まだだれも押していない投稿の分。 */
	public static List<Stamp> none() {
		return KINDS.stream().map(kind -> new Stamp(kind, 0, false)).toList();
	}

}
