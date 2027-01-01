package com.example.hinata.post;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 写真を、パソコンのフォルダーに置く。手元で使う。 */
@Component
@ConditionalOnProperty(name = "app.photo-storage", havingValue = "folder")
class PhotoFolder implements PhotoStorage {

	private final Path directory;

	PhotoFolder(@Value("${app.photo-dir}") String directory) {
		this.directory = Path.of(directory).toAbsolutePath();
	}

	@Override
	public void save(String name, byte[] bytes) throws IOException {
		Files.createDirectories(this.directory);
		Files.write(this.directory.resolve(name), bytes);
	}

	@Override
	public void delete(String name) throws IOException {
		Files.deleteIfExists(this.directory.resolve(name));
	}

	@Override
	public byte[] read(String name) throws IOException {
		try {
			return Files.readAllBytes(this.directory.resolve(name));
		}
		catch (NoSuchFileException ex) {
			return null;
		}
	}

}
