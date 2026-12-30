package com.example.hinata.auth;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

/** テストで送る画像を、その場で作る道具。写真のファイルは使わない。撮った場所は、架空の座標（海の上）。 */
final class TestImages {

	/** 撮った場所の情報と一緒に入れる目印。保存した写真やログに出てきたら、情報が残っている。 */
	static final String SECRET = "himitsu-no-basho";

	/** JPEG の区切りの番号。APP1 には EXIF（撮った場所など）が入る。 */
	private static final int APP1 = 0xE1;

	private static final int APP13 = 0xED;

	private static final int COMMENT = 0xFE;

	/** 区切り 1 つに入る中身の上限。 */
	private static final int MAX_SEGMENT = 65_533;

	private TestImages() {
	}

	// ---- ふつうの画像 ----

	static byte[] jpeg(Color color, int width, int height) {
		return encode("jpg", filled(color, width, height));
	}

	static byte[] png(Color color, int width, int height) {
		return encode("png", filled(color, width, height));
	}

	/** 左半分は透明（隠れた色は赤）、右半分は青の PNG。 */
	static byte[] halfTransparentPng(int width, int height) {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				image.setRGB(x, y, (x < width / 2) ? 0x00FF0000 : 0xFF0000FF);
			}
		}
		return encode("png", image);
	}

	/** 白黒 2 色の PNG。縦と横が大きくても、ファイルは小さい。 */
	static byte[] hugePng(int width, int height) {
		return encode("png", new BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY));
	}

	static byte[] encode(String format, BufferedImage image) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try {
			if (!ImageIO.write(image, format, out)) {
				throw new IllegalStateException(format + " を作れない");
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		return out.toByteArray();
	}

	static BufferedImage filled(Color color, int width, int height) {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(color);
		graphics.fillRect(0, 0, width, height);
		graphics.dispose();
		return image;
	}

	static BufferedImage read(byte[] image) {
		try {
			return ImageIO.read(new ByteArrayInputStream(image));
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	// ---- 特別な画像 ----

	/** 正しい JPEG のまま、コメントを足して、ちょうどの大きさにする。 */
	static byte[] jpegOfSize(int bytes) {
		byte[] image = jpeg(Color.ORANGE, 40, 30);
		int rest = bytes - image.length;
		List<byte[]> comments = new ArrayList<>();
		while (rest > 0) {
			int size = Math.min(rest, MAX_SEGMENT + 4);
			// 残りが、区切りの最小（4 バイト）より小さくならないようにする
			if (rest - size > 0 && rest - size < 4) {
				size -= 4;
			}
			comments.add(segment(COMMENT, new byte[size - 4]));
			rest -= size;
		}
		return insert(image, afterFirstSegment(image), join(comments));
	}

	/** 撮った場所・カメラの名前・コメントなどを、いろいろな入れ方で全部入れた JPEG。画像の後ろにも余分な文字を付ける。 */
	static byte[] jpegWithLocation() {
		byte[] image = jpeg(Color.ORANGE, 40, 30);
		byte[] added = join(List.of(segment(APP1, join(List.of(ascii("Exif\0\0"), exif()))),
				segment(APP1, ascii("http://ns.adobe.com/xap/1.0/\0<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">" + SECRET
						+ "</x:xmpmeta>")),
				segment(APP13, ascii("Photoshop 3.0\0" + SECRET)), segment(COMMENT, ascii(SECRET))));
		return join(List.of(insert(image, afterFirstSegment(image), added), ascii(SECRET)));
	}

	/** 撮った場所と文字の情報を入れた PNG。 */
	static byte[] pngWithLocation() {
		// 最初の 33 バイトは、PNG の印と、縦横の大きさの部分
		return insert(png(Color.ORANGE, 40, 30), 33,
				join(List.of(chunk("eXIf", exif()), chunk("tEXt", ascii("Comment\0" + SECRET)))));
	}

	/** 縦と横を大きく名乗るだけの PNG。中身は 1 画素分しか無い。 */
	static byte[] pngClaiming(int width, int height) {
		byte[] image = png(Color.ORANGE, 1, 1);
		byte[] header = Arrays.copyOfRange(image, 16, 29);
		ByteBuffer.wrap(header).putInt(width).putInt(height);
		return join(List.of(Arrays.copyOf(image, 8), chunk("IHDR", header),
				Arrays.copyOfRange(image, 33, image.length)));
	}

	/** EXIF の中身（TIFF の形）。カメラの名前の欄に目印、GPS の欄に架空の座標（北緯 10 度・西経 160 度の海の上）。 */
	private static byte[] exif() {
		byte[] camera = ascii(SECRET + "\0");
		int cameraAt = 8 + 2 + 2 * 12 + 4;
		int gpsAt = cameraAt + camera.length + camera.length % 2;
		int numbersAt = gpsAt + 2 + 4 * 12 + 4;
		ByteBuffer tiff = ByteBuffer.allocate(numbersAt + 2 * 24);
		tiff.put(ascii("MM")).putShort((short) 42).putInt(8);
		tiff.putShort((short) 2);
		entry(tiff, 0x010F, 2, camera.length).putInt(cameraAt);
		entry(tiff, 0x8825, 4, 1).putInt(gpsAt);
		tiff.putInt(0);
		tiff.position(cameraAt).put(camera).position(gpsAt);
		tiff.putShort((short) 4);
		entry(tiff, 1, 2, 2).put(ascii("N\0\0\0"));
		entry(tiff, 2, 5, 3).putInt(numbersAt);
		entry(tiff, 3, 2, 2).put(ascii("W\0\0\0"));
		entry(tiff, 4, 5, 3).putInt(numbersAt + 24);
		tiff.putInt(0);
		for (int number : new int[] { 10, 20, 30, 160, 10, 20 }) {
			tiff.putInt(number).putInt(1);
		}
		return tiff.array();
	}

	private static ByteBuffer entry(ByteBuffer tiff, int tag, int type, int count) {
		return tiff.putShort((short) tag).putShort((short) type).putInt(count);
	}

	// ---- JPEG の中を見る ----

	/** 絵の本体より前にある、区切りの番号を順に返す。 */
	static List<Integer> jpegMarkers(byte[] jpeg) {
		List<Integer> markers = new ArrayList<>();
		int at = 2;
		while (true) {
			if ((jpeg[at] & 0xFF) != 0xFF) {
				throw new IllegalArgumentException("JPEG の区切りが読めない 位置=" + at);
			}
			int marker = jpeg[at + 1] & 0xFF;
			markers.add(marker);
			// 0xDA から先は、絵の本体
			if (marker == 0xDA) {
				return markers;
			}
			at += 2 + sizeAt(jpeg, at + 2);
		}
	}

	// ---- 部品 ----

	private static int sizeAt(byte[] jpeg, int at) {
		return (jpeg[at] & 0xFF) << 8 | (jpeg[at + 1] & 0xFF);
	}

	private static int afterFirstSegment(byte[] jpeg) {
		return 4 + sizeAt(jpeg, 4);
	}

	private static byte[] segment(int marker, byte[] content) {
		return ByteBuffer.allocate(content.length + 4)
			.put((byte) 0xFF)
			.put((byte) marker)
			.putShort((short) (content.length + 2))
			.put(content)
			.array();
	}

	private static byte[] chunk(String type, byte[] content) {
		CRC32 crc = new CRC32();
		crc.update(ascii(type));
		crc.update(content);
		return ByteBuffer.allocate(content.length + 12)
			.putInt(content.length)
			.put(ascii(type))
			.put(content)
			.putInt((int) crc.getValue())
			.array();
	}

	private static byte[] insert(byte[] image, int at, byte[] added) {
		return join(List.of(Arrays.copyOf(image, at), added, Arrays.copyOfRange(image, at, image.length)));
	}

	private static byte[] join(List<byte[]> parts) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		parts.forEach(out::writeBytes);
		return out.toByteArray();
	}

	private static byte[] ascii(String text) {
		return text.getBytes(StandardCharsets.US_ASCII);
	}

}
