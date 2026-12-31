package com.example.hinata.post;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 写真のファイルの置き場。ファイル名はここで決め、送られてきた名前は使わない。公開の時は S3 に替える。 */
@Component
public class PhotoFolder {

	private final Path directory;

	PhotoFolder(@Value("${app.photo-dir}") String directory) {
		this.directory = Path.of(directory).toAbsolutePath();
	}

	public String newName() {
		return UUID.randomUUID() + ".jpg";
	}

	public void save(String name, byte[] bytes) throws IOException {
		Files.createDirectories(this.directory);
		Files.write(this.directory.resolve(name), bytes);
	}

	public void delete(String name) throws IOException {
		Files.deleteIfExists(this.directory.resolve(name));
	}

	/** ファイルが無い時は null。 */
	public byte[] read(String name) throws IOException {
		try {
			return Files.readAllBytes(this.directory.resolve(name));
		}
		catch (NoSuchFileException ex) {
			return null;
		}
	}

}
