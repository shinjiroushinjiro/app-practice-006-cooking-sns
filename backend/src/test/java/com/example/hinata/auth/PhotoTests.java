package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.JsonNode;

/**
 * 写真の投稿と表示の受け入れ条件 P11〜P16 のうち、API で確かめられる物と、守り（ファイル名・ログ・片付け）。
 * 矢印で切り替える・「外す」・灰色の枠など、画面の動きはここでは確かめない。
 */
class PhotoTests extends PostApiTestSupport {

	/** 1 枚の上限。5MB は、本文の上限（16KB）と同じ数え方で、5×1024×1024 バイト。 */
	private static final int MAX_PHOTO_BYTES = 5 * 1024 * 1024;

	/** JPEG は細かい色が少し変わるので、このくらいの違いは同じ色とみなす。 */
	private static final int COLOR_GAP = 12;

	// ---- テストで使う画像そのもの ----

	@Test
	void 前提_テスト用の画像が思いどおりに作れている() {
		// ここが違うと、下のテストが別の理由で成功・失敗してしまう
		assertThat(TestImages.jpegOfSize(MAX_PHOTO_BYTES)).hasSize(MAX_PHOTO_BYTES);
		assertThat(TestImages.jpegOfSize(MAX_PHOTO_BYTES + 1)).hasSize(MAX_PHOTO_BYTES + 1);
		for (byte[] image : List.of(TestImages.jpegOfSize(MAX_PHOTO_BYTES), TestImages.jpegWithLocation(),
				TestImages.pngWithLocation())) {
			BufferedImage read = TestImages.read(image);
			assertThat(read.getWidth()).isEqualTo(40);
			assertThat(read.getHeight()).isEqualTo(30);
			assertColor(read, 20, 15, Color.ORANGE);
		}
		assertThat(TestImages.jpegMarkers(TestImages.jpegWithLocation())).contains(0xE1, 0xED, 0xFE);
		assertThat(text(TestImages.jpegWithLocation())).contains("Exif", TestImages.SECRET);
		assertThat(text(TestImages.pngWithLocation())).contains("eXIf", TestImages.SECRET);
	}

	// ---- P11 写真を付けて投稿し、見る ----

	@Test
	void P11_写真を2枚付けて投稿すると一覧の一番上に送った順で出てほかの人も見られる() throws Exception {
		createdPost(ken, "先にあった料理", "先の感想");

		JsonNode created = createdPost(hana, DISH, BODY, TestImages.jpeg(Color.RED, 40, 30),
				TestImages.jpeg(Color.BLUE, 30, 40));

		assertPost(created, NAME, DISH, BODY, true);
		List<Long> ids = imageIdsOf(created);
		assertThat(ids).hasSize(2).doesNotHaveDuplicates();
		for (String viewer : List.of(hana, ken)) {
			JsonNode top = postsOf(page(viewer, "")).getFirst();
			assertThat(top.get("id").asLong()).isEqualTo(created.get("id").asLong());
			assertThat(imageIdsOf(top)).containsExactlyElementsOf(ids);
			assertPhoto(ids.get(0), viewer, 40, 30, Color.RED);
			assertPhoto(ids.get(1), viewer, 30, 40, Color.BLUE);
		}
	}

	@Test
	void P11_4枚まで付けられ同じ名前でも混ざらず送った順に並ぶ() throws Exception {
		List<Color> colors = List.of(Color.BLUE, Color.RED, Color.GREEN, Color.YELLOW);

		// createdPost は、どの写真も同じ名前（photo.jpg）で送る
		JsonNode created = createdPost(hana, DISH, BODY,
				colors.stream().map(color -> TestImages.jpeg(color, 40, 30)).toArray(byte[][]::new));

		List<Long> ids = imageIdsOf(created);
		assertThat(ids).hasSize(4).doesNotHaveDuplicates();
		assertThat(imageIdsOf(postsOf(page(hana, "")).getFirst())).containsExactlyElementsOf(ids);
		for (int i = 0; i < 4; i++) {
			assertPhoto(ids.get(i), hana, 40, 30, colors.get(i));
			assertThat(db.sql("select position from post_images where id = ?").param(ids.get(i)).query(Integer.class).single())
				.isEqualTo(i + 1);
		}
		assertThat(savedFiles()).hasSize(4);
	}

	@Test
	void PNGもJPEGに作り直し透明な所は白にする() throws Exception {
		JsonNode created = createdPost(hana, DISH, BODY, TestImages.png(Color.GREEN, 40, 30),
				TestImages.halfTransparentPng(64, 32));

		List<Long> ids = imageIdsOf(created);
		assertPhoto(ids.get(0), hana, 40, 30, Color.GREEN);
		BufferedImage second = TestImages.read(photo(ids.get(1), hana));
		assertColor(second, 12, 16, Color.WHITE);
		assertColor(second, 52, 16, Color.BLUE);
	}

	@Test
	void 名前や名乗った形式が違っても中身がJPEGかPNGなら受け取る() throws Exception {
		Form form = form(DISH, BODY).photo("memo.txt", "text/plain", TestImages.jpeg(Color.RED, 40, 30))
			.photo("shashin.jpg", "image/jpeg", TestImages.png(Color.BLUE, 40, 30));

		List<Long> ids = imageIdsOf(created(postForm(form, bearer(hana))));

		assertThat(ids).hasSize(2);
		assertPhoto(ids.get(0), hana, 40, 30, Color.RED);
		assertPhoto(ids.get(1), hana, 40, 30, Color.BLUE);
	}

	@Test
	void 写真の無い古い投稿は空の配列になり写真のある投稿と並んでも一覧は崩れない() throws Exception {
		List<Long> posts = insertPosts(11);
		// 写真の番号の順と、並ぶ順（position）は、逆にしてある
		Map<Long, List<Long>> expected = new LinkedHashMap<>();
		for (int i = 0; i < posts.size(); i++) {
			expected.put(posts.get(i), insertImages(posts.get(i), i % 5));
		}

		JsonNode page = page(hana, "");

		// 写真が何枚あっても、投稿は 10 件ずつ
		assertThat(idsOf(postsOf(page))).containsExactlyElementsOf(posts.reversed().subList(0, 10));
		assertThat(hasMore(page)).isTrue();
		for (JsonNode post : postsOf(page)) {
			assertThat(imageIdsOf(post)).containsExactlyElementsOf(expected.get(post.get("id").asLong()));
		}
		JsonNode next = page(hana, "?before=" + posts.get(1));
		assertThat(idsOf(postsOf(next))).containsExactly(posts.get(0));
		assertThat(imageIdsOf(postsOf(next).getFirst())).isEmpty();
		assertThat(hasMore(next)).isFalse();
	}

	// ---- P12 写真なし ----

	@Test
	void P12_写真が無い時や写真の欄が空の時は断る() throws Exception {
		assertPhotoRefused("写真が無い", form(DISH, BODY));
		// 何も選ばずに送った時の、ブラウザーの形
		assertPhotoRefused("名前も中身も空", form(DISH, BODY).photo("", "application/octet-stream", new byte[0]));
		assertPhotoRefused("中身が空", form(DISH, BODY).photo(new byte[0]));
		assertPhotoRefused("ファイルではなく文字", form(DISH, BODY).text("photos", "photo.jpg"));
	}

	// ---- P13 枚数・形式・大きさ ----

	@Test
	void P13_写真が5枚以上なら断る() throws Exception {
		for (int count : new int[] { 5, 6, 20 }) {
			Form form = form(DISH, BODY);
			for (int i = 0; i < count; i++) {
				form.photo(PHOTO);
			}
			assertPhotoRefused(count + " 枚", form);
		}
	}

	@Test
	void P13_名前と名乗った形式が正しくても中身がJPEGかPNGでなければ断る() throws Exception {
		BufferedImage picture = TestImages.filled(Color.RED, 40, 30);
		Map<String, byte[]> refused = new LinkedHashMap<>();
		// GIF と BMP は、Java の標準の機能で読めてしまうので、形式を見分けていないと通る
		refused.put("GIF", TestImages.encode("gif", picture));
		refused.put("BMP", TestImages.encode("bmp", picture));
		refused.put("SVG", ascii("<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"));
		refused.put("HTML", ascii("<html><script>alert(1)</script></html>"));
		refused.put("PDF", ascii("%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF"));
		refused.put("文字", ascii("kore wa shashin dewa nai"));

		for (Map.Entry<String, byte[]> entry : refused.entrySet()) {
			assertPhotoRefused(entry.getKey(), form(DISH, BODY).photo("photo.jpg", "image/jpeg", entry.getValue()));
			assertPhotoRefused(entry.getKey(), form(DISH, BODY).photo("photo.png", "image/png", entry.getValue()));
		}
	}

	@Test
	void P13_壊れた画像は断る() throws Exception {
		byte[] jpeg = TestImages.jpeg(Color.RED, 400, 300);
		byte[] png = TestImages.png(Color.RED, 400, 300);
		Map<String, byte[]> refused = new LinkedHashMap<>();
		refused.put("JPEG の印だけ", Arrays.copyOf(jpeg, 3));
		refused.put("途中で切れた JPEG", Arrays.copyOf(jpeg, jpeg.length / 2));
		refused.put("JPEG の印の後がでたらめ", join(Arrays.copyOf(jpeg, 3), ascii("detarame".repeat(50))));
		refused.put("PNG の印だけ", Arrays.copyOf(png, 8));
		refused.put("途中で切れた PNG", Arrays.copyOf(png, png.length / 2));
		refused.put("PNG の印の後がでたらめ", join(Arrays.copyOf(png, 8), ascii("detarame".repeat(50))));

		for (Map.Entry<String, byte[]> entry : refused.entrySet()) {
			assertPhotoRefused(entry.getKey(), form(DISH, BODY).photo(entry.getValue()));
		}
	}

	@Test
	void P13_1枚だけ使えない時もほかの写真を残さず全部断る() throws Exception {
		byte[] broken = ascii("kore wa shashin dewa nai");

		assertPhotoRefused("最後が使えない", form(DISH, BODY).photo(PHOTO).photo(PHOTO).photo(PHOTO).photo(broken));
		assertPhotoRefused("最初が使えない", form(DISH, BODY).photo(broken).photo(PHOTO));
	}

	@Test
	void P13_1枚5MBちょうどを4枚まで受け取る() throws Exception {
		byte[] photo = TestImages.jpegOfSize(MAX_PHOTO_BYTES);

		assertThat(imageIdsOf(createdPost(hana, DISH, BODY, photo, photo, photo, photo))).hasSize(4);
	}

	@Test
	void P13_1枚でも5MBを1バイト超えたら断る() throws Exception {
		byte[] tooLarge = TestImages.jpegOfSize(MAX_PHOTO_BYTES + 1);

		assertPhotoRefused("1 枚だけ", form(DISH, BODY).photo(tooLarge));
		assertPhotoRefused("2 枚目が超える", form(DISH, BODY).photo(PHOTO).photo(tooLarge));
	}

	@Test
	void P13_縦かける横が4千万画素ちょうどなら受け取り超えたら断る() throws Exception {
		assertPhotoRefused("8000×5001", form(DISH, BODY).photo(TestImages.hugePng(8000, 5001)));

		assertThat(imageIdsOf(createdPost(hana, DISH, BODY, TestImages.hugePng(8000, 5000)))).hasSize(1);
	}

	/** 小さなファイルで大きさだけを名乗り、読み込む時にメモリーを使い切らせる攻撃。2 行目は、かけ算が int に入らず 0 になる。 */
	@ParameterizedTest
	@CsvSource({ "30000,30000", "65536,65536", "2147483647,2147483647" })
	void P13_とても大きいと名乗るだけの画像も断り失敗の記録にならない(int width, int height) throws Exception {
		int linesBefore = logLines().size();

		assertPhotoRefused(width + "×" + height, form(DISH, BODY).photo(TestImages.pngClaiming(width, height)));

		assertThat(eventLines(linesBefore, "failure")).isEmpty();
	}

	@Test
	void 行はあるのにファイルが無い写真は404になる() throws Exception {
		long id = imageIdsOf(createdPost(hana, DISH, BODY)).getFirst();
		for (Path file : savedFiles()) {
			Files.delete(file);
		}

		assertThat(getImage(id, hana).statusCode()).isEqualTo(404);
	}

	// ---- P15 撮った場所の情報 ----

	@Test
	void P15_撮った場所などの付いた情報は返す写真にも保存したファイルにも残らない() throws Exception {
		JsonNode created = createdPost(hana, DISH, BODY, TestImages.jpegWithLocation(), TestImages.pngWithLocation());

		for (long id : imageIdsOf(created)) {
			assertPhoto(id, ken, 40, 30, Color.ORANGE);
			assertNoExtraInformation(photo(id, ken));
		}
		// 送られた元のファイルを、別に取っておくこともしない
		List<Path> files = savedFiles();
		assertThat(files).hasSize(2);
		for (Path file : files) {
			assertNoExtraInformation(Files.readAllBytes(file));
		}
	}

	// ---- P16 ログインしていない人 ----

	@Test
	void P16_ログインしていない人や使えないtokenでは写真を見られない() throws Exception {
		long id = imageIdsOf(createdPost(hana, DISH, BODY)).getFirst();
		// ログインした人には見える写真で確かめる
		assertThat(getImage(id, ken).statusCode()).isEqualTo(200);

		for (Map.Entry<String, String[]> entry : unusableHeaders().entrySet()) {
			assertUnauthorized(entry.getKey(), get(IMAGES + id, entry.getValue()));
			// その番号の写真があるかどうかも教えない
			assertUnauthorized(entry.getKey(), get(IMAGES + Long.MAX_VALUE, entry.getValue()));
		}
	}

	@Test
	void 無い番号の写真は404になる() throws Exception {
		long id = imageIdsOf(createdPost(hana, DISH, BODY)).getFirst();

		for (long missing : new long[] { id + 1, 0, -1, Long.MAX_VALUE }) {
			assertThat(getImage(missing, hana).statusCode()).as("番号 %d", missing).isEqualTo(404);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "1.5", "photo.jpg", "%2e%2e%2fapp.log", "9223372036854775808" })
	void 写真の番号が数字でない時や桁あふれの時は断る(String id) throws Exception {
		assertThat(get(IMAGES + id, bearer(hana)).statusCode()).isIn(400, 404);
	}

	// ---- 保存先とファイル名 ----

	@Test
	void 送られたファイル名は使わず保存先の外にも書かない() throws Exception {
		List<String> names = List.of("../warui.jpg", "../../warui.jpg", "..\\..\\warui.jpg", "/warui.jpg",
				PHOTO_AREA.resolve("warui.jpg").toString(), "warui.html", "warui.jpg/../../warui.jpg", "わるい warui.jpg");
		for (String name : names) {
			Form form = form(DISH, BODY).photo(name, "image/jpeg", PHOTO);
			assertThat(postForm(form, bearer(hana)).statusCode()).as(name).isEqualTo(201);
		}

		List<Path> files = savedFiles();
		assertThat(files).hasSize(names.size())
			.allMatch(file -> file.startsWith(PHOTO_DIR))
			.noneMatch(file -> file.toString().contains("warui"));
		assertThat(db.sql("select path from post_images").query(String.class).list()).hasSize(names.size())
			.noneMatch(path -> path.contains("warui") || path.contains(".."));
	}

	// ---- 途中で失敗した時の片付け ----

	@Test
	void 写真の行の保存に失敗したら投稿の行もファイルも残さない() throws Exception {
		HttpResponse<String> response;
		// 2 枚目の行だけを断る決まりを、一時的に足す
		db.sql("alter table post_images add constraint test_refuse_second check (position < 2) not valid").update();
		try {
			response = postForm(form(DISH, BODY).photo(PHOTO).photo(PHOTO), bearer(hana));
		}
		finally {
			db.sql("alter table post_images drop constraint test_refuse_second").update();
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertNothingSaved();
	}

	@Test
	void ファイルの保存に失敗したら投稿の行も写真の行も残さない() throws Exception {
		Path away = PHOTO_DIR.resolveSibling("photos-away");
		HttpResponse<String> response;
		// 保存先のフォルダーを、同じ名前のファイルに置きかえて、書けないようにする
		Files.move(PHOTO_DIR, away);
		Files.createFile(PHOTO_DIR);
		try {
			response = postForm(form(DISH, BODY).photo(PHOTO), bearer(hana));
		}
		finally {
			Files.delete(PHOTO_DIR);
			Files.move(away, PHOTO_DIR);
		}

		assertThat(response.statusCode()).isEqualTo(500);
		assertThat(response.body()).doesNotContain("photos", "Exception");
		assertNothingSaved();
	}

	// ---- 写真の表の決まり ----

	@Test
	void 写真の行は投稿を消すと一緒に消え同じ順番や5枚目は入らない() {
		List<Long> posts = insertPosts(2);
		insertImages(posts.get(0), 4);
		insertImages(posts.get(1), 1);

		// 同じ投稿の同じ順番・決まりの外の順番・無い投稿
		assertThatThrownBy(() -> insertImage(posts.get(0), 4)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> insertImage(posts.get(1), 5)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> insertImage(posts.get(1), 0)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> insertImage(Long.MAX_VALUE, 1)).isInstanceOf(DataIntegrityViolationException.class);
		assertThat(imageCount()).isEqualTo(5);

		db.sql("delete from posts where id = ?").param(posts.get(0)).update();

		assertThat(imageCount()).isOne();
	}

	// ---- ログ ----

	@Test
	void 写真の元の名前と中身と料理名と感想をログに残さない(CapturedOutput output) throws Exception {
		String file = "himitsu-no-shashin";
		String dish = "himitsu-no-ryori";
		String body = "himitsu-no-kansou";
		String notPhoto = "himitsu-no-nakami";
		int linesBefore = logLines().size();

		// うまくいく時
		Form good = form(dish, body).photo(file + ".jpg", "image/jpeg", TestImages.jpegWithLocation());
		long id = imageIdsOf(created(postForm(good, bearer(hana)))).getFirst();
		assertThat(getImage(id, ken).statusCode()).isEqualTo(200);
		// 断る時（写真でない・大きすぎる・途中で切れた形）と、無い番号
		assertThat(postForm(form(dish, body).photo(file + ".jpg", "image/jpeg", ascii(notPhoto)), bearer(hana)).statusCode())
			.isEqualTo(400);
		assertThat(postForm(form(dish, body).photo(file + ".jpg", "image/jpeg", TestImages.jpegOfSize(MAX_PHOTO_BYTES + 1)),
				bearer(hana))
			.statusCode()).isEqualTo(400);
		assertThat(postBytes(POSTS, Form.CONTENT_TYPE,
				form(dish, body).photo(file + ".jpg", "image/jpeg", ascii(notPhoto)).unfinished(), bearer(hana))
			.statusCode()).isEqualTo(400);
		assertThat(getImage(Long.MAX_VALUE, hana).statusCode()).isEqualTo(404);

		// 写真の窓口は、実際の番号ではなく型で残す
		List<JsonNode> lines = requestLines(linesBefore);
		assertThat(lines).hasSize(6);
		assertThat(List.of(lines.get(1), lines.get(5))).extracting(line -> line.get("route").asString())
			.containsOnly("/api/images/{id}");
		assertNotLogged(output, linesBefore, file, dish, body, notPhoto, TestImages.SECRET, hana, ken);
	}

	// ---- 道具 ----

	/** 400 で断り、何も残さず、ログには欄の名前（photos）だけを残す。 */
	private void assertPhotoRefused(String reason, Form form) throws Exception {
		int linesBefore = logLines().size();

		HttpResponse<String> response = postForm(form, bearer(hana));

		assertThat(response.statusCode()).as(reason).isEqualTo(400);
		assertNothingSaved();
		assertThat(eventLines(linesBefore, "input_refused")).as(reason)
			.singleElement()
			.satisfies(line -> assertThat(line.get("fields").asString()).isEqualTo("photos"));
	}

	private byte[] photo(long id, String token) throws IOException, InterruptedException {
		HttpResponse<byte[]> response = getImage(id, token);
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().allValues("Content-Type")).containsExactly("image/jpeg");
		// 中身も JPEG であること
		assertThat(response.body()).startsWith(0xFF, 0xD8, 0xFF);
		return response.body();
	}

	private void assertPhoto(long id, String token, int width, int height, Color color) throws Exception {
		BufferedImage image = TestImages.read(photo(id, token));
		assertThat(image.getWidth()).isEqualTo(width);
		assertThat(image.getHeight()).isEqualTo(height);
		assertColor(image, width / 2, height / 2, color);
	}

	private static void assertColor(BufferedImage image, int x, int y, Color expected) {
		Color actual = new Color(image.getRGB(x, y));
		assertThat(Math.abs(actual.getRed() - expected.getRed())).as("赤 %s", actual).isLessThanOrEqualTo(COLOR_GAP);
		assertThat(Math.abs(actual.getGreen() - expected.getGreen())).as("緑 %s", actual).isLessThanOrEqualTo(COLOR_GAP);
		assertThat(Math.abs(actual.getBlue() - expected.getBlue())).as("青 %s", actual).isLessThanOrEqualTo(COLOR_GAP);
	}

	/** 絵を出すのに要る区切りだけで、EXIF などの入る所（APP0 と APP14 のほかの APP と、コメント）が無い。 */
	private static void assertNoExtraInformation(byte[] jpeg) {
		assertThat(text(jpeg)).doesNotContain(TestImages.SECRET, "Exif", "adobe:ns:meta");
		assertThat(TestImages.jpegMarkers(jpeg))
			.noneMatch(marker -> marker == 0xFE || (marker >= 0xE1 && marker <= 0xEF && marker != 0xEE));
		// 絵の終わりの印の後ろに、何も付いていない
		assertThat(jpeg).endsWith(0xFF, 0xD9);
	}

	private static String text(byte[] bytes) {
		return new String(bytes, StandardCharsets.ISO_8859_1);
	}

	private static byte[] ascii(String text) {
		return text.getBytes(StandardCharsets.US_ASCII);
	}

	private static byte[] join(byte[] first, byte[] second) {
		byte[] all = Arrays.copyOf(first, first.length + second.length);
		System.arraycopy(second, 0, all, first.length, second.length);
		return all;
	}

}
