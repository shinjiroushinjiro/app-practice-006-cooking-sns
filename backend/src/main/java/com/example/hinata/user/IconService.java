package com.example.hinata.user;

import java.io.IOException;

import com.example.hinata.post.PhotoFolder;
import com.example.hinata.user.IconMapper.Icon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** アイコンのファイルと、DB の名前を、そろえて替える役。 */
@Service
class IconService {

	private static final Logger log = LoggerFactory.getLogger(IconService.class);

	private final IconMapper icons;

	private final PhotoFolder folder;

	IconService(IconMapper icons, PhotoFolder folder) {
		this.icons = icons;
		this.folder = folder;
	}

	/**
	 * 新しいファイルを書く → DB を替える → 前のファイルを消す、の順。途中で失敗しても、前のアイコンが残る。
	 * userId には、access token の番号だけを渡す。
	 */
	void replace(long userId, byte[] photo) throws IOException {
		String name = this.folder.newName();
		Icon before;
		try {
			this.folder.save(name, photo);
			before = this.icons.replace(userId, name);
			if (before == null) {
				throw new IllegalStateException("替える人がいない");
			}
		}
		catch (IOException | RuntimeException ex) {
			try {
				this.folder.delete(name);
			}
			catch (IOException failure) {
				// 片付けに失敗しても、元の失敗を伝える
				ex.addSuppressed(failure);
			}
			throw ex;
		}
		if (before.path() != null) {
			deleteOld(userId, before.path());
		}
	}

	private void deleteOld(long userId, String name) {
		try {
			this.folder.delete(name);
		}
		catch (IOException ex) {
			// 替えるのは済んでいるので、成功のままにする。例外の文にはフォルダーの場所が入るので、書かない
			log.atWarn()
				.addKeyValue("event", "icon_delete_failed")
				.addKeyValue("userId", userId)
				.addKeyValue("file", name)
				.log("替える前のアイコンのファイルが残った 番号={} ファイル={}", userId, name);
		}
	}

}
