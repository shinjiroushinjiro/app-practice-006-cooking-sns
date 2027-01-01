package com.example.hinata.post;

import java.io.IOException;
import java.util.UUID;

/** 写真のファイルの置き場。app.photo-storage で、フォルダー（folder）か S3（s3）を選ぶ。どちらも、失敗は IOException で伝える。 */
public interface PhotoStorage {

	/** ファイル名はここで決め、送られてきた名前は使わない。 */
	default String newName() {
		return UUID.randomUUID() + ".jpg";
	}

	void save(String name, byte[] bytes) throws IOException;

	/** ファイルが無い時は、何もしない。 */
	void delete(String name) throws IOException;

	/** ファイルが無い時は null。 */
	byte[] read(String name) throws IOException;

}
