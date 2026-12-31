package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * 自分のアイコンを替える（PUT /api/me/icon）受け入れ条件 I1・I3・I5・I7 の API の分と、途中の失敗。
 * 変わってよいのは、自分の行の icon_path と、自分のアイコンのファイルだけ。
 */
class EditIconTests extends PostApiTestSupport {

	private static final String MY_ICON = "/api/me/icon";

	private static final String THIRD_ID = "aoi01";

	private static final String NEW_NAME_FORM = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.jpg";

	/** 1 枚の上限。5MB は、投稿の写真と同じ 5×1024×1024 バイト。 */
	private static final int MAX_BYTES = 5 * 1024 * 1024;

	/** JPEG は細かい色が少し変わるので、このくらいの違いは同じ色とみなす。 */
	private static final int COLOR_GAP = 12;

	@Autowired
	private TransactionTemplate transaction;

	// ---- I1 選ぶ、替える ----

	@Test
	void I1_初めて選ぶと自分のアイコンだけが入り本人もほかの人も見られる() throws Exception {
		prepareThreePeople();
		long target = userId(OTHER_ID);
		Files.delete(iconFile(target));
		db.sql("update users set icon_path = null where id = ?").param(target).update();
		int filesBefore = savedFiles().size();

		assertChanged(ken, target, icon(TestImages.jpeg(Color.RED, 40, 30)), Color.RED);

		assertThat(savedFiles()).hasSize(filesBefore + 1);
	}

	@Test
	void I1_もう一度替えると前のファイルだけが消えほかの人のアイコンも投稿の写真も変わらない() throws Exception {
		prepareThreePeople();
		// 番号が真ん中の人が替える
		long target = userId(OTHER_ID);
		int filesBefore = savedFiles().size();

		// 前後の比べ方は assertChanged の中
		assertChanged(ken, target, icon(TestImages.jpeg(Color.RED, 40, 30)), Color.RED);
		assertChanged(ken, target, icon(TestImages.jpeg(Color.BLUE, 40, 30)), Color.BLUE);

		assertThat(savedFiles()).hasSize(filesBefore);
	}

	@Test
	void I1_同じ写真をもう一度送っても新しい名前で保存し消えて見られなくなることは無い() throws Exception {
		prepareThreePeople();
		byte[] same = TestImages.jpeg(Color.RED, 40, 30);

		assertChanged(hana, userId(ID), icon(same), Color.RED);
		assertChanged(hana, userId(ID), icon(same), Color.RED);
	}

	@Test
	void I1_名前や名乗った形式が違っても中身がJPEGかPNGならJPEGで保存する() throws Exception {
		prepareThreePeople();

		assertChanged(hana, userId(ID),
				new IconForm().file("icon", "memo.txt", "text/plain", TestImages.jpeg(Color.RED, 40, 30)), Color.RED);
		assertChanged(hana, userId(ID),
				new IconForm().file("icon", "photo.jpg", "image/jpeg", TestImages.png(Color.BLUE, 40, 30)), Color.BLUE);
	}

	// ---- I3 使えない写真 ----

	@Test
	void I3_中身がJPEGかPNGでない物や壊れた画像は断り前のアイコンが残る() throws Exception {
		prepareThreePeople();
		BufferedImage picture = TestImages.filled(Color.RED, 40, 30);
		byte[] jpeg = TestImages.jpeg(Color.RED, 400, 300);
		byte[] png = TestImages.png(Color.RED, 400, 300);
		Map<String, byte[]> refused = new LinkedHashMap<>();
		// GIF と BMP は、Java の標準の機能で読めてしまうので、形式を見分けていないと通る
		refused.put("GIF", TestImages.encode("gif", picture));
		refused.put("BMP", TestImages.encode("bmp", picture));
		refused.put("SVG", ascii("<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"));
		refused.put("文字", ascii("kore wa shashin dewa nai"));
		refused.put("JPEG の印だけ", Arrays.copyOf(jpeg, 3));
		refused.put("途中で切れた JPEG", Arrays.copyOf(jpeg, jpeg.length / 2));
		refused.put("PNG の印だけ", Arrays.copyOf(png, 8));
		refused.put("途中で切れた PNG", Arrays.copyOf(png, png.length / 2));

		for (Map.Entry<String, byte[]> entry : refused.entrySet()) {
			assertIconRefused(entry.getKey(), icon(entry.getValue()));
		}
	}

	@Test
	void I3_欄が無い時や空の時や2つ以上の時は断り前のアイコンが残る() throws Exception {
		prepareThreePeople();
		byte[] broken = ascii("kore wa shashin dewa nai");

		assertIconRefused("欄が無い", new IconForm().text("name", "なまえ"));
		assertIconRefused("別の名前の欄だけ", new IconForm().file("photos", "photo.jpg", "image/jpeg", PHOTO));
		assertIconRefused("ファイルではなく文字", new IconForm().text("icon", "photo.jpg"));
		// 何も選ばずに送った時の、ブラウザーの形
		assertIconRefused("名前も中身も空", new IconForm().file("icon", "", "application/octet-stream", new byte[0]));
		assertIconRefused("中身が空", icon(new byte[0]));
		assertIconRefused("2 つ", icon(PHOTO).file("icon", "photo.jpg", "image/jpeg", PHOTO));
		assertIconRefused("2 つ目が使えない", icon(PHOTO).file("icon", "photo.jpg", "image/jpeg", broken));
		assertIconRefused("2 つ目が空", icon(PHOTO).file("icon", "", "application/octet-stream", new byte[0]));
		assertIconRefused("3 つ", icon(PHOTO).file("icon", "a.jpg", "image/jpeg", PHOTO)
			.file("icon", "b.jpg", "image/jpeg", PHOTO));
	}

	@Test
	void I3_5MBちょうどは受け取り1バイト超えたら断る() throws Exception {
		prepareThreePeople();

		assertIconRefused("5MB を 1 バイト超える", icon(TestImages.jpegOfSize(MAX_BYTES + 1)));

		assertChanged(hana, userId(ID), icon(TestImages.jpegOfSize(MAX_BYTES)), Color.ORANGE);
	}

	@Test
	void I3_4千万画素ちょうどは受け取り超えたら断る() throws Exception {
		prepareThreePeople();

		assertIconRefused("8000×5001", icon(TestImages.hugePng(8000, 5001)));
		// 小さなファイルで大きさだけを名乗る攻撃。2 つ目は、かけ算が int に入らず 0 になる
		assertIconRefused("30000×30000 と名乗る", icon(TestImages.pngClaiming(30000, 30000)));
		assertIconRefused("65536×65536 と名乗る", icon(TestImages.pngClaiming(65536, 65536)));

		assertThat(putIcon(hana, icon(TestImages.hugePng(8000, 5000))).statusCode()).isEqualTo(204);
	}

	// ---- I5 ほかの人の番号や、決めていない値 ----

	@ParameterizedTest
	@CsvSource({ "true,false", "false,true", "true,true" })
	void I5_番号や保存先を本文やqueryに付けても無視し変わるのは自分のアイコンだけ(boolean inBody, boolean inQuery)
			throws Exception {
		prepareThreePeople();

		// けんさんだけが先生。2 人とも、相手の番号と、相手が今使っているファイルの名前を付ける
		assertExtraIgnored(hana, userId(ID), userId(OTHER_ID), inBody, inQuery);
		assertExtraIgnored(ken, userId(OTHER_ID), userId(ID), inBody, inQuery);
	}

	@Test
	void I5_送られたファイル名は使わず保存先の外にもほかの人のファイルにも書かない() throws Exception {
		prepareThreePeople();
		String othersIcon = iconOf(userId(OTHER_ID));
		List<String> names = List.of("../warui.jpg", "../../../warui.jpg", "..\\..\\warui.jpg", "/warui.jpg",
				PHOTO_AREA.resolve("warui.jpg").toString(), "warui.html", "warui.jpg/../../warui.jpg", "わるい warui.jpg",
				othersIcon, "../photos/" + othersIcon);

		for (String name : names) {
			assertChanged(hana, userId(ID), new IconForm().file("icon", name, "image/jpeg", PHOTO), Color.ORANGE);
		}

		assertThat(savedFiles()).allMatch(file -> file.getParent().equals(PHOTO_DIR))
			.noneMatch(file -> file.toString().contains("warui"));
	}

	@Test
	void I5_番号を付けて替える窓口や消す窓口は無く先生でもほかの人の分は変えられない() throws Exception {
		prepareThreePeople();
		// 自分の窓口は使える（まだ何も作っていない時の 404 と区別する）
		assertChanged(ken, userId(OTHER_ID), icon(PHOTO), Color.ORANGE);
		Saved before = saved();

		for (long target : new long[] { userId(ID), userId(OTHER_ID) }) {
			for (String path : List.of("/api/users/" + target + "/icon", MY_ICON + "/" + target)) {
				for (String method : List.of("PUT", "POST", "DELETE")) {
					assertThat(sendForm(method, path, icon(PHOTO), bearer(ken)).statusCode()).as("%s %s", method, path)
						.isIn(404, 405);
				}
			}
		}
		assertThat(saved()).isEqualTo(before);
	}

	// ---- I7 撮った場所の情報 ----

	@Test
	void I7_撮った場所などの付いた情報は保存したファイルにもGETの返事にも残らない() throws Exception {
		prepareThreePeople();
		long target = userId(ID);

		for (byte[] photo : List.of(TestImages.jpegWithLocation(), TestImages.pngWithLocation())) {
			// 元のファイルを別に取っておいていないことも、この中で確かめる
			assertChanged(hana, target, icon(photo), Color.ORANGE);

			assertNoExtraInformation(Files.readAllBytes(iconFile(target)));
			assertNoExtraInformation(getIcon(target, hana));
			assertNoExtraInformation(getIcon(target, ken));
		}
	}

	// ---- 途中の失敗 ----

	@Test
	void ファイルの保存に失敗したら500だけを返し前のアイコンが残る(CapturedOutput output) throws Exception {
		prepareThreePeople();
		Saved before = saved();
		int linesBefore = logLines().size();
		Path away = PHOTO_DIR.resolveSibling("photos-away");
		HttpResponse<String> response;
		// 保存先のフォルダーを、同じ名前のファイルに置きかえて、書けないようにする
		Files.move(PHOTO_DIR, away);
		try {
			Files.createFile(PHOTO_DIR);
			response = putIcon(hana, secretNamed(PHOTO));
		}
		finally {
			Files.deleteIfExists(PHOTO_DIR);
			Files.move(away, PHOTO_DIR);
		}

		assertFailed(response, before, linesBefore, output);
		assertChanged(hana, userId(ID), icon(PHOTO), Color.ORANGE);
	}

	/** すぐに失敗する時と、確定（commit）の時に失敗する時。後の方は、確定の前に前のファイルを消す間違いを見つける。 */
	@ParameterizedTest
	@ValueSource(strings = {
			"create trigger test_refuse_icon before update on users for each row execute function test_refuse_icon()",
			"create constraint trigger test_refuse_icon after update on users deferrable initially deferred"
					+ " for each row execute function test_refuse_icon()" })
	void DBの更新に失敗したら500だけを返し前のアイコンが残り新しいファイルは残らない(String trigger,
			CapturedOutput output) throws Exception {
		prepareThreePeople();
		Saved before = saved();
		int linesBefore = logLines().size();
		HttpResponse<String> response;
		try {
			// 例外の文に、行の中身が入るようにする
			db.sql("""
					create function test_refuse_icon() returns trigger language plpgsql as
					$$ begin raise exception 'himitsureigai % %', old.login_id, new.icon_path; end $$
					""").update();
			db.sql(trigger).update();
			response = putIcon(hana, secretNamed(PHOTO));
		}
		finally {
			// トリガーも一緒に外れる
			db.sql("drop function if exists test_refuse_icon() cascade").update();
		}

		assertFailed(response, before, linesBefore, output);
		// 失敗の元が無くなれば、替えられる
		assertChanged(hana, userId(ID), icon(PHOTO), Color.ORANGE);
	}

	@Test
	void 前のファイルを消せなくても替えるのは成功し残ったファイルの名前がログに残る(CapturedOutput output)
			throws Exception {
		prepareThreePeople();
		long target = userId(ID);
		String oldIcon = iconOf(target);
		Path stuck = PHOTO_DIR.resolve(oldIcon);
		try {
			// 中身のある同じ名前のフォルダーに替えて、消せないようにする
			Files.delete(stuck);
			Files.createDirectory(stuck);
			Files.writeString(stuck.resolve("inside.txt"), "x");
			Saved before = savedExceptIcon(target);
			int linesBefore = logLines().size();

			HttpResponse<String> response = putIcon(hana, secretNamed(TestImages.jpeg(Color.RED, 40, 30)));

			assertThat(response.statusCode()).isEqualTo(204);
			assertThat(response.body()).isEmpty();
			assertThat(iconOf(target)).matches(NEW_NAME_FORM).isNotEqualTo(oldIcon);
			assertThat(savedExceptIcon(target)).isEqualTo(before);
			assertIconSeen(target, Color.RED);
			assertThat(eventLines(linesBefore, "icon_delete_failed")).singleElement().satisfies(line -> {
				assertThat(line.get("level").asString()).isEqualTo("WARN");
				assertThat(line.get("userId").asLong()).isEqualTo(target);
				assertThat(line.get("file").asString()).isEqualTo(oldIcon);
			});
			assertThat(eventLines(linesBefore, "failure")).isEmpty();
			assertNoSecretLogged(output, linesBefore);
		}
		finally {
			Files.deleteIfExists(stuck.resolve("inside.txt"));
			Files.deleteIfExists(stuck);
		}
	}

	@Test
	void 前のファイルが既に無くてもふつうに替えられ消せなかった記録は出ない() throws Exception {
		prepareThreePeople();
		Files.delete(iconFile(userId(ID)));

		// 記録が出ないことは、この中で確かめる
		assertChanged(hana, userId(ID), icon(TestImages.jpeg(Color.RED, 40, 30)), Color.RED);
	}

	// ---- 同時 ----

	/** 自分の行をテストが先に lock し、2 つとも順番待ちになってから放す。必ず、2 つの更新が重なる。 */
	@Test
	void 同じ人が2つ同時に替えても両方成功し最後のアイコンのファイルだけが残る() throws Exception {
		prepareThreePeople();
		long target = userId(ID);
		String oldIcon = iconOf(target);
		Saved before = savedExceptIcon(target);

		try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
			List<Future<HttpResponse<String>>> results = transaction.execute(status -> {
				db.sql("select id from users where id = ? for update").param(target).query(Long.class).single();
				List<Future<HttpResponse<String>>> sent = Stream.of(Color.RED, Color.BLUE)
					.map(color -> threads.submit(() -> putIcon(hana, icon(TestImages.jpeg(color, 40, 30)))))
					.toList();
				// どちらかが先に返った時（窓口が無いなど）は、待たずに下の確認で失敗させる
				await().atMost(Duration.ofSeconds(10))
					.pollInterval(Duration.ofMillis(20))
					.until(() -> waitingForLock() == 2 || sent.stream().anyMatch(Future::isDone));
				return sent;
			});
			for (Future<HttpResponse<String>> result : results) {
				assertThat(result.get().statusCode()).isEqualTo(204);
			}
		}

		// 前のファイルか、負けた方のファイルが残っていれば、ここで余分に出てくる
		assertThat(savedExceptIcon(target)).isEqualTo(before);
		assertThat(iconOf(target)).matches(NEW_NAME_FORM).isNotEqualTo(oldIcon);
		assertThat(iconFile(target)).isRegularFile();
		assertThat(getIcon(target, ken)).isEqualTo(getIcon(target, hana));
	}

	// ---- ログ ----

	@Test
	void 替えた時も断った時も元のファイル名と中身と場所とtokenをログに残さず窓口は型で残す(CapturedOutput output)
			throws Exception {
		prepareThreePeople();
		int linesBefore = logLines().size();

		assertThat(putIcon(hana, secretNamed(TestImages.jpegWithLocation())).statusCode()).isEqualTo(204);
		HttpResponse<String> refused = putIcon(hana, secretNamed(ascii("himitsu-no-nakami")));

		assertThat(refused.statusCode()).isEqualTo(400);
		assertThat(refused.body()).doesNotContain("himitsu", PHOTO_AREA.getFileName().toString(), "Exception");
		List<JsonNode> lines = requestLines(linesBefore);
		assertThat(lines).extracting(line -> line.get("status").asInt()).containsExactly(204, 400);
		assertThat(lines).extracting(line -> line.get("route").asString()).containsOnly(MY_ICON);
		assertNoSecretLogged(output, linesBefore);
	}

	// ---- 送る物を作って、API を呼ぶ ----

	/** 欄の名前を自由に決められる multipart/form-data。 */
	private static final class IconForm {

		private static final String BOUNDARY = "hinata-icon-boundary";

		private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

		IconForm text(String name, Object value) {
			write("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value
					+ "\r\n");
			return this;
		}

		IconForm file(String name, String fileName, String contentType, byte[] content) {
			write("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + name + "\"; filename=\"" + fileName
					+ "\"\r\nContent-Type: " + contentType + "\r\n\r\n");
			bytes.writeBytes(content);
			write("\r\n");
			return this;
		}

		byte[] finished() {
			ByteArrayOutputStream all = new ByteArrayOutputStream();
			all.writeBytes(bytes.toByteArray());
			all.writeBytes(("--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
			return all.toByteArray();
		}

		private void write(String text) {
			bytes.writeBytes(text.getBytes(StandardCharsets.UTF_8));
		}

	}

	private static IconForm icon(byte[] photo) {
		return new IconForm().file("icon", "photo.jpg", "image/jpeg", photo);
	}

	/** 元のファイル名が、ログや返事に出てこないかを見る時に使う。 */
	private static IconForm secretNamed(byte[] photo) {
		return new IconForm().file("icon", "himitsu-no-shashin.jpg", "image/jpeg", photo);
	}

	private HttpResponse<String> putIcon(String token, IconForm form) throws IOException, InterruptedException {
		return sendForm("PUT", MY_ICON, form, bearer(token));
	}

	private HttpResponse<String> sendForm(String method, String path, IconForm form, String... headers)
			throws IOException, InterruptedException {
		return send(HttpRequest.newBuilder(uri(path))
			.header("Content-Type", "multipart/form-data; boundary=" + IconForm.BOUNDARY)
			.method(method, BodyPublishers.ofByteArray(form.finished())), headers);
	}

	private byte[] getIcon(long userId, String token) throws IOException, InterruptedException {
		HttpResponse<byte[]> response = sendForBytes(HttpRequest.newBuilder(uri("/api/users/" + userId + "/icon")),
				bearer(token));
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().allValues("Content-Type")).containsExactly("image/jpeg");
		// 中身も JPEG であること
		assertThat(response.body()).startsWith(0xFF, 0xD8, 0xFF);
		return response.body();
	}

	// ---- 結果を確かめる ----

	/** 204 で本文は空。自分の icon_path とファイルだけが新しい物に替わり、ほかは全部そのまま。2 人とも新しい絵を見られる。 */
	private void assertChanged(String token, long userId, IconForm form, Color color) throws Exception {
		String oldIcon = iconOf(userId);
		Saved before = savedExceptIcon(userId);
		int linesBefore = logLines().size();

		HttpResponse<String> response = putIcon(token, form);

		assertThat(response.statusCode()).isEqualTo(204);
		assertThat(response.body()).isEmpty();
		// 列に入るのはファイル名だけ
		assertThat(iconOf(userId)).matches(NEW_NAME_FORM).isNotEqualTo(oldIcon);
		assertThat(iconFile(userId)).isRegularFile();
		// 前のファイルが残っていれば、ここで余分に出てくる
		assertThat(savedExceptIcon(userId)).isEqualTo(before);
		assertThat(eventLines(linesBefore, "icon_delete_failed")).isEmpty();
		assertThat(eventLines(linesBefore, "failure")).isEmpty();
		assertIconSeen(userId, color);
	}

	private void assertIconSeen(long userId, Color color) throws Exception {
		for (String viewer : List.of(hana, ken)) {
			BufferedImage image = TestImages.read(getIcon(userId, viewer));
			assertThat(image.getWidth()).isEqualTo(40);
			assertThat(image.getHeight()).isEqualTo(30);
			assertColor(image, color);
		}
	}

	/** 400 で断り、行もファイルも何も変えず、ログには欄の名前（icon）だけを 1 行残す。 */
	private void assertIconRefused(String reason, IconForm form) throws Exception {
		Saved before = saved();
		int linesBefore = logLines().size();

		HttpResponse<String> response = putIcon(hana, form);

		assertThat(response.statusCode()).as(reason).isEqualTo(400);
		assertThat(saved()).as(reason).isEqualTo(before);
		assertThat(eventLines(linesBefore, "input_refused")).as(reason)
			.singleElement()
			.satisfies(line -> assertThat(line.get("fields").asString()).isEqualTo("icon"));
		assertThat(eventLines(linesBefore, "failure")).as(reason).isEmpty();
	}

	/** 500 だけを返し、行もファイルも何も変わらず、返事にもログにも中の情報が出ない。 */
	private void assertFailed(HttpResponse<String> response, Saved before, int linesBefore, CapturedOutput output)
			throws Exception {
		assertThat(response.statusCode()).isEqualTo(500);
		// 保存先のフォルダーの名前（photos）も出さない
		assertThat(response.body()).doesNotContain("himitsu", "photos", "Exception", "test_refuse_icon", ID);
		assertThat(saved()).isEqualTo(before);
		assertThat(eventLines(linesBefore, "failure")).hasSize(1);
		assertThat(eventLines(linesBefore, "icon_delete_failed")).isEmpty();
		assertNoSecretLogged(output, linesBefore);
	}

	/** 例外の文・フォルダーの場所・元のファイル名・写真の中の情報・token。 */
	private void assertNoSecretLogged(CapturedOutput output, int linesBefore) throws IOException {
		assertNotLogged(output, linesBefore, "himitsu", PHOTO_AREA.getFileName().toString(), "photos-away", hana, ken);
	}

	/** 相手の番号や保存先を付けて替え、自分のアイコンだけが替わることを確かめる。 */
	private void assertExtraIgnored(String token, long self, long other, boolean inBody, boolean inQuery)
			throws Exception {
		String othersIcon = iconOf(other);
		IconForm form = new IconForm();
		if (inBody) {
			for (String name : List.of("id", "userId", "user_id")) {
				form.text(name, other);
			}
			for (String name : List.of("icon_path", "iconPath", "path", "file", "fileName")) {
				form.text(name, othersIcon);
			}
			form.text("name", "にせもの（架空）").text("is_teacher", "true");
			// 別の欄のファイルは、保存しない
			form.file("photos", othersIcon, "image/jpeg", PHOTO);
		}
		form.file("icon", "photo.jpg", "image/jpeg", TestImages.jpeg(Color.RED, 40, 30));
		String query = inQuery ? "?id=" + other + "&userId=" + other + "&user_id=" + other + "&icon_path=" + othersIcon
				+ "&iconPath=../warui.jpg&file=" + othersIcon + "&name=nise&icon=" + othersIcon : "";
		String oldIcon = iconOf(self);
		Saved before = savedExceptIcon(self);

		HttpResponse<String> response = sendForm("PUT", MY_ICON + query, form, bearer(token));

		assertThat(response.statusCode()).isEqualTo(204);
		assertThat(iconOf(self)).matches(NEW_NAME_FORM).isNotIn(oldIcon, othersIcon);
		assertThat(savedExceptIcon(self)).isEqualTo(before);
		assertIconSeen(self, Color.RED);
	}

	private static void assertColor(BufferedImage image, Color expected) {
		Color actual = new Color(image.getRGB(image.getWidth() / 2, image.getHeight() / 2));
		assertThat(Math.abs(actual.getRed() - expected.getRed())).as("赤 %s", actual).isLessThanOrEqualTo(COLOR_GAP);
		assertThat(Math.abs(actual.getGreen() - expected.getGreen())).as("緑 %s", actual).isLessThanOrEqualTo(COLOR_GAP);
		assertThat(Math.abs(actual.getBlue() - expected.getBlue())).as("青 %s", actual).isLessThanOrEqualTo(COLOR_GAP);
	}

	/** 絵を出すのに要る区切りだけで、EXIF などの入る所（APP0 と APP14 のほかの APP と、コメント）が無い。 */
	private static void assertNoExtraInformation(byte[] jpeg) {
		assertThat(new String(jpeg, StandardCharsets.ISO_8859_1)).doesNotContain(TestImages.SECRET, "Exif",
				"adobe:ns:meta");
		assertThat(TestImages.jpegMarkers(jpeg))
			.noneMatch(marker -> marker == 0xFE || (marker >= 0xE1 && marker <= 0xEF && marker != 0xEE));
		// 絵の終わりの印の後ろに、何も付いていない
		assertThat(jpeg).endsWith(0xFF, 0xD9);
	}

	private static byte[] ascii(String text) {
		return text.getBytes(StandardCharsets.US_ASCII);
	}

	// ---- DB とフォルダーを見る・変える ----

	/**
	 * 3 人の名前と一言とアイコンの絵を同じにして、番号のほかの物で行やファイルを選ぶ間違いも見つける。
	 * ほかの列には初めの値と違う値を入れ、うっかり初めの値に戻す間違いも見つける。
	 */
	private void prepareThreePeople() throws Exception {
		assertThat(register(THIRD_ID, PASSWORD).statusCode()).isEqualTo(201);
		db.sql("""
				update users set name = ?, bio = '煮物が好きです', failed_count = 3,
				locked_until = now() + interval '10 minutes', created_at = now() - interval '3 days'
				""").param(NAME).update();
		db.sql("update users set is_teacher = true where login_id = ?").param(OTHER_ID).update();
		db.sql("update users set is_suspended = true where login_id = ?").param(THIRD_ID).update();
		for (String loginId : List.of(ID, OTHER_ID, THIRD_ID)) {
			String name = UUID.randomUUID() + ".jpg";
			Files.write(PHOTO_DIR.resolve(name), TestImages.jpeg(Color.GREEN, 40, 30));
			db.sql("update users set icon_path = ? where login_id = ?").params(name, loginId).update();
		}
		for (String token : List.of(hana, ken)) {
			long post = createdPost(token, DISH, BODY, PHOTO, PHOTO).get("id").asLong();
			db.sql("insert into comments (post_id, user_id, body) values (?, ?, 'おいしそうですね')")
				.params(post, userId(ID))
				.update();
			db.sql("insert into stamps (post_id, user_id, kind) values (?, ?, 'like')")
				.params(post, userId(ID))
				.update();
		}
	}

	/** 選んでいない時は null。 */
	private String iconOf(long userId) {
		return (String) db.sql("select icon_path from users where id = ?")
			.param(userId)
			.query()
			.singleRow()
			.get("icon_path");
	}

	private Path iconFile(long userId) {
		return PHOTO_DIR.resolve(iconOf(userId));
	}

	/** 行の lock が空くのを待っている、DB の接続の数。 */
	private int waitingForLock() {
		return db.sql("select count(distinct pid) from pg_locks where not granted").query(Integer.class).single();
	}

	/** 全部の表の全部の行と列、保存先とまわりの全部のファイルの、ある時の姿。前後で丸ごと比べる。 */
	private record Saved(Map<String, List<String>> tables, Map<Path, Integer> files) {
	}

	private Saved saved() throws IOException {
		// 0 番の人はいないので、全部になる
		return savedExceptIcon(0);
	}

	/** その人の icon_path の列と、それが指すファイルだけを除いた姿。替える前と後で、同じになるはずの分。 */
	private Saved savedExceptIcon(long userId) throws IOException {
		Map<String, List<String>> tables = new LinkedHashMap<>();
		// 後から足した表も入る
		for (String table : db.sql("""
				select table_name from information_schema.tables where table_schema = 'public' order by table_name
				""").query(String.class).list()) {
			tables.put(table, db.sql("select t::text from \"" + table + "\" t order by 1").query(String.class).list());
		}
		assertThat(tables).containsKeys("users", "posts", "post_images", "comments", "stamps", "refresh_tokens");
		tables.put("users", db.sql("""
				select (case when id = ? then to_jsonb(u) - 'icon_path' else to_jsonb(u) end)::text
				from users u order by id
				""").param(userId).query(String.class).list());

		List<Path> excluded = db.sql("select icon_path from users where id = ? and icon_path is not null")
			.param(userId)
			.query(String.class)
			.list()
			.stream()
			.map(PHOTO_DIR::resolve)
			.toList();
		Map<Path, Integer> files = new LinkedHashMap<>();
		for (Path file : savedFiles()) {
			if (!excluded.contains(file)) {
				files.put(file, Arrays.hashCode(Files.readAllBytes(file)));
			}
		}
		return new Saved(tables, files);
	}

}
