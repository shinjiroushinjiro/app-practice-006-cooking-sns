package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.Arrays;

import com.example.hinata.post.PhotoConverter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

/** 大きい写真を縮めて保存すること。元の大きさのまま広げると、小さいサーバーではメモリーが足りなくなる。 */
class PhotoShrinkTests {

	private final PhotoConverter converter = new PhotoConverter();

	@ParameterizedTest
	@CsvSource({ "3999,30,3999,30", "4000,3000,2000,1500", "3000,4000,1500,2000", "5999,40,3000,20",
			"6000,4000,2000,1334", "8000,5000,2000,1250", "20000,1,2000,1" })
	void 長い辺が4000以上なら縦横の比を保って縮め4000より小さければそのまま(int width, int height, int newWidth, int newHeight)
			throws IOException {
		BufferedImage made = TestImages.read(convert(TestImages.hugePng(width, height)));

		assertThat(made.getWidth()).isEqualTo(newWidth);
		assertThat(made.getHeight()).isEqualTo(newHeight);
	}

	@ParameterizedTest
	@ValueSource(strings = { "jpg", "png" })
	void 縮めても絵の位置と色は変わらない(String format) throws IOException {
		BufferedImage source = TestImages.filled(Color.BLUE, 4000, 1000);
		source.createGraphics().fillRect(0, 0, 2000, 1000);

		BufferedImage made = TestImages.read(convert(TestImages.encode(format, source)));

		assertThat(made.getWidth()).isEqualTo(2000);
		assertNear(new Color(made.getRGB(500, 250)), Color.WHITE);
		assertNear(new Color(made.getRGB(1500, 250)), Color.BLUE);
	}

	@Test
	void 縮めても透明な所は白になる() throws IOException {
		BufferedImage made = TestImages.read(convert(TestImages.halfTransparentPng(4000, 100)));

		assertThat(made.getWidth()).isEqualTo(2000);
		assertNear(new Color(made.getRGB(500, 25)), Color.WHITE);
		assertNear(new Color(made.getRGB(1500, 25)), Color.BLUE);
	}

	@ParameterizedTest
	@ValueSource(strings = { "jpg", "png" })
	void 途中で切れた大きい写真は縮める時も断る(String format) throws IOException {
		byte[] whole = TestImages.encode(format, TestImages.filled(Color.BLUE, 4000, 3000));

		assertThat(convert(whole)).isNotNull();
		assertThat(convert(Arrays.copyOf(whole, whole.length / 2))).isNull();
	}

	private byte[] convert(byte[] photo) throws IOException {
		return this.converter.toJpeg(new MockMultipartFile("photos", photo));
	}

	private static void assertNear(Color actual, Color expected) {
		assertThat(actual.getRed()).isBetween(expected.getRed() - 10, expected.getRed() + 10);
		assertThat(actual.getGreen()).isBetween(expected.getGreen() - 10, expected.getGreen() + 10);
		assertThat(actual.getBlue()).isBetween(expected.getBlue() - 10, expected.getBlue() + 10);
	}

}
