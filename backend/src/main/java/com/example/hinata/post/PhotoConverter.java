package com.example.hinata.post;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * 送られてきた写真を確かめて、JPEG に作り直す役。絵だけを描き直すので、撮った場所などの付いた情報は残らない。
 * 形式は、ファイル名や Content-Type ではなく、中身の始めの印で決める。
 */
@Component
public class PhotoConverter {

	/** 1 枚の上限（5MB）。 */
	private static final long MAX_BYTES = 5L * 1024 * 1024;

	/** 縦×横の上限。小さなファイルで大きな縦横を名乗り、メモリーを使い切らせるのを防ぐ。 */
	private static final long MAX_PIXELS = 40_000_000L;

	/** 長い辺がこの 2 倍以上の写真は、これより小さくならない範囲で縮める。画面から送る写真は 1600 までなので、縮まない。 */
	private static final int SHRINK_SIDE = 2000;

	private static final float QUALITY = 0.9f;

	private static final byte[] JPEG_SIGN = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF };

	private static final byte[] PNG_SIGN = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' };

	/** 使えない写真なら null。大きな写真はメモリーを多く使うので、1 枚ずつ順番に作り直す。 */
	public synchronized byte[] toJpeg(MultipartFile file) throws IOException {
		if (file.getSize() > MAX_BYTES) {
			return null;
		}
		byte[] bytes = file.getBytes();
		String format;
		if (startsWith(bytes, JPEG_SIGN)) {
			format = "jpeg";
		}
		else if (startsWith(bytes, PNG_SIGN)) {
			format = "png";
		}
		else {
			return null;
		}
		BufferedImage image = read(bytes, format);
		return (image == null) ? null : write(image);
	}

	private static boolean startsWith(byte[] bytes, byte[] sign) {
		return bytes.length >= sign.length && Arrays.equals(bytes, 0, sign.length, sign, 0, sign.length);
	}

	/** 壊れている・大きすぎる時は null。 */
	private static BufferedImage read(byte[] bytes, String format) {
		ImageReader reader = ImageIO.getImageReadersByFormatName(format).next();
		try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
			// 途中で切れた JPEG は、例外にならず警告だけで読めるので、警告が出たら壊れているとみなす
			AtomicBoolean warned = new AtomicBoolean();
			reader.addIIOReadWarningListener((source, warning) -> warned.set(true));
			reader.setInput(input, true, true);
			long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
			if (pixels <= 0 || pixels > MAX_PIXELS) {
				return null;
			}
			// 全部を広げてから縮めると、メモリーが足りなくなる。読む時に、縦も横も step 個に 1 個の画素だけを取る
			int step = Math.max(1, Math.max(reader.getWidth(0), reader.getHeight(0)) / SHRINK_SIDE);
			ImageReadParam param = reader.getDefaultReadParam();
			param.setSourceSubsampling(step, step, 0, 0);
			BufferedImage image = reader.read(0, param);
			return warned.get() ? null : image;
		}
		catch (IOException | RuntimeException ex) {
			// 壊れた画像では、読む部品がいろいろな例外を出す。どれも「使えない写真」
			return null;
		}
		finally {
			reader.dispose();
		}
	}

	private static byte[] write(BufferedImage source) throws IOException {
		BufferedImage plain = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = plain.createGraphics();
		// 透明な所は白
		graphics.drawImage(source, 0, 0, Color.WHITE, null);
		graphics.dispose();

		ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (var output = new MemoryCacheImageOutputStream(bytes)) {
			writer.setOutput(output);
			ImageWriteParam param = writer.getDefaultWriteParam();
			param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			param.setCompressionQuality(QUALITY);
			writer.write(null, new IIOImage(plain, null, null), param);
		}
		finally {
			writer.dispose();
		}
		return bytes.toByteArray();
	}

}
