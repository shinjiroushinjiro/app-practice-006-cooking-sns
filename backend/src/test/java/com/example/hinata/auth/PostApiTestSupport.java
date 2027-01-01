package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** 投稿と写真のテストで一緒に使う道具。2 人がログインした所から始める。写真は、テスト用のフォルダーに保存させる。 */
@Import(PostApiTestSupport.SqlCounter.class)
abstract class PostApiTestSupport extends AuthApiTestSupport {

	static final String POSTS = "/api/posts";

	static final String IMAGES = "/api/images/";

	static final String ME = "/api/me";

	static final String OTHER_ID = "ken01";

	static final String OTHER_NAME = "けん（架空）";

	static final String DISH = "かぼちゃの煮物";

	static final String BODY = "甘くできました";

	/** テストが片付ける範囲。保存先はこの中の深い所に置き、外にはみ出したファイルを見つけられるようにする。 */
	static final Path PHOTO_AREA = Path.of("build", "test-photos").toAbsolutePath();

	static final Path PHOTO_DIR = PHOTO_AREA.resolve(Path.of("a", "b", "photos"));

	/** 中身は何でもよい時に付ける写真。 */
	static final byte[] PHOTO = TestImages.jpeg(Color.ORANGE, 40, 30);

	@Value("${app.token-key}")
	private String tokenKey;

	/** はな（架空）さんの access token。 */
	String hana;

	/** けん（架空）さんの access token。 */
	String ken;

	@DynamicPropertySource
	static void photoDir(DynamicPropertyRegistry registry) {
		registry.add("app.photo-dir", PHOTO_DIR::toString);
	}

	@BeforeEach
	void prepareTwoPeople() throws Exception {
		Files.createDirectories(PHOTO_DIR);
		deleteSavedFiles();
		assertThat(register(OTHER_ID, PASSWORD).statusCode()).isEqualTo(201);
		rename(OTHER_ID, OTHER_NAME);
		hana = accessTokenOf(login(ID, PASSWORD));
		ken = accessTokenOf(login(OTHER_ID, PASSWORD));
	}

	/** MyBatis が DB に送る SQL を数える。投稿 1 件ごとに問い合わせる形（N+1）を見つけるため。 */
	@Intercepts(@Signature(type = StatementHandler.class, method = "prepare",
			args = { Connection.class, Integer.class }))
	static class SqlCounter implements Interceptor {

		static final AtomicInteger COUNT = new AtomicInteger();

		@Override
		public Object intercept(Invocation invocation) throws Throwable {
			COUNT.incrementAndGet();
			return invocation.proceed();
		}

	}

	// ---- 送る物を作る ----

	/** 文字とファイルを一緒に送る形（multipart/form-data）。ブラウザーの FormData と同じ並べ方。 */
	static final class Form {

		private static final String BOUNDARY = "hinata-test-boundary";

		static final String CONTENT_TYPE = "multipart/form-data; boundary=" + BOUNDARY;

		private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

		Form text(String name, Object value) {
			write("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n");
			return this;
		}

		Form photo(byte[] photo) {
			return photo("photo.jpg", "image/jpeg", photo);
		}

		Form photo(String fileName, String contentType, byte[] photo) {
			write("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"photos\"; filename=\"" + fileName
					+ "\"\r\nContent-Type: " + contentType + "\r\n\r\n");
			bytes.writeBytes(photo);
			write("\r\n");
			return this;
		}

		/** 終わりの印が無い、途中で切れた形。 */
		byte[] unfinished() {
			return bytes.toByteArray();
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

	/** 料理名と感想だけの形。写真は、呼ぶ側で足す。 */
	static Form form(String dishName, String body) {
		return new Form().text("dishName", dishName).text("body", body);
	}

	// ---- API を呼ぶ ----

	static String[] bearer(String token) {
		return new String[] { "Authorization", "Bearer " + token };
	}

	HttpResponse<String> get(String path, String... headers) throws IOException, InterruptedException {
		return send(HttpRequest.newBuilder(uri(path)), headers);
	}

	HttpResponse<byte[]> getImage(long id, String token) throws IOException, InterruptedException {
		return sendForBytes(HttpRequest.newBuilder(uri(IMAGES + id)), bearer(token));
	}

	HttpResponse<String> postForm(Form form, String... headers) throws IOException, InterruptedException {
		return postBytes(POSTS, Form.CONTENT_TYPE, form.finished(), headers);
	}

	HttpResponse<String> postBytes(String path, String contentType, byte[] body, String... headers)
			throws IOException, InterruptedException {
		return send(HttpRequest.newBuilder(uri(path))
			.header("Content-Type", contentType)
			.POST(BodyPublishers.ofByteArray(body)), headers);
	}

	/** 写真を付けて投稿し、201 の返事を読む。写真を渡さない時は、1 枚付ける。 */
	JsonNode createdPost(String token, String dishName, String body, byte[]... photos) throws Exception {
		Form form = form(dishName, body);
		for (byte[] photo : (photos.length == 0) ? new byte[][] { PHOTO } : photos) {
			form.photo(photo);
		}
		return created(postForm(form, bearer(token)));
	}

	JsonNode created(HttpResponse<String> response) {
		assertThat(response.statusCode()).isEqualTo(201);
		return JSON.readTree(response.body());
	}

	JsonNode page(String token, String query) throws Exception {
		HttpResponse<String> response = get(POSTS + query, bearer(token));
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode page = JSON.readTree(response.body());
		assertThat(page.propertyNames()).containsExactlyInAnyOrder("posts", "hasMore");
		return page;
	}

	/** ログインしていない時や、使えない token の時の見出しを、断る理由ごとに返す。 */
	Map<String, String[]> unusableHeaders() throws Exception {
		HttpResponse<String> login = login(ID, PASSWORD);
		Instant now = Instant.now();
		byte[] key = Base64.getDecoder().decode(tokenKey);
		// 同じ作り方の、期限内の token は通る（下の期限切れが、期限だけの理由で断られると分かる）
		assertThat(get(ME, bearer(signedToken(userId(ID), now.plusSeconds(600), key))).statusCode()).isEqualTo(200);
		String[] parts = hana.split("\\.");

		Map<String, String[]> refused = new LinkedHashMap<>();
		refused.put("token が無い", new String[0]);
		refused.put("でたらめ", bearer("nisemono"));
		refused.put("Bearer が無い", new String[] { "Authorization", hana });
		refused.put("期限切れ", bearer(signedToken(userId(ID), now.minusSeconds(5), key)));
		refused.put("別の鍵の署名", bearer(signedToken(userId(ID), now.plusSeconds(600), new byte[32])));
		refused.put("署名なし", bearer(encode("{\"alg\":\"none\"}") + "." + parts[1] + "."));
		refused.put("別の人の中身に差し替え", bearer(parts[0] + "." + ken.split("\\.")[1] + "." + parts[2]));
		refused.put("refresh token", bearer(refreshTokenOf(login)));
		refused.put("Cookie だけ", new String[] { "Cookie", COOKIE_NAME + "=" + refreshTokenOf(login) });
		return refused;
	}

	/** このアプリの決まり（HS256）で、token を手で作る。期限を自由に決めるため。 */
	private static String signedToken(long userId, Instant expiresAt, byte[] key) throws Exception {
		String content = encode("{\"alg\":\"HS256\"}") + "." + encode("{\"sub\":\"" + userId + "\",\"iat\":"
				+ expiresAt.minusSeconds(900).getEpochSecond() + ",\"exp\":" + expiresAt.getEpochSecond() + "}");
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(key, "HmacSHA256"));
		byte[] signature = mac.doFinal(content.getBytes(StandardCharsets.US_ASCII));
		return content + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
	}

	private static String encode(String json) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
	}

	// ---- 返事を読む ----

	/** 1 件の形。決めた項目だけで、ログイン ID などの余分な物は返さない。書いた人の番号が合うかは ProfileTests。 */
	static void assertPost(JsonNode post, String authorName, String dishName, String body, boolean mine) {
		assertThat(post.propertyNames()).containsExactlyInAnyOrder("id", "authorId", "authorName", "dishName", "body",
				"createdAt", "mine", "imageIds", "stamps", "commentCount", "pinned", "viewCount");
		assertThat(post.get("pinned").isBoolean()).isTrue();
		assertThat(post.get("id").isIntegralNumber()).isTrue();
		assertThat(post.get("authorId").isIntegralNumber()).isTrue();
		assertThat(post.get("authorName").asString()).isEqualTo(authorName);
		assertThat(post.get("dishName").asString()).isEqualTo(dishName);
		assertThat(post.get("body").asString()).isEqualTo(body);
		assertThat(post.get("mine").isBoolean()).isTrue();
		assertThat(post.get("mine").asBoolean()).as("mine").isEqualTo(mine);
		imageIdsOf(post);
		createdAtOf(post);
	}

	/** ISO 8601 の文字として読めなければ失敗する。 */
	static Instant createdAtOf(JsonNode post) {
		assertThat(post.get("createdAt").isString()).isTrue();
		return OffsetDateTime.parse(post.get("createdAt").asString()).toInstant();
	}

	/** 数の配列でなければ失敗する。 */
	static List<Long> imageIdsOf(JsonNode post) {
		assertThat(post.has("imageIds")).as("imageIds がある").isTrue();
		assertThat(post.get("imageIds").isArray()).as("imageIds は配列").isTrue();
		List<Long> ids = new ArrayList<>();
		for (JsonNode id : post.get("imageIds")) {
			assertThat(id.isIntegralNumber()).isTrue();
			ids.add(id.asLong());
		}
		return ids;
	}

	static List<JsonNode> postsOf(JsonNode page) {
		assertThat(page.get("posts").isArray()).isTrue();
		List<JsonNode> posts = new ArrayList<>();
		for (JsonNode post : page.get("posts")) {
			posts.add(post);
		}
		return posts;
	}

	static List<Long> idsOf(List<JsonNode> posts) {
		return posts.stream().map(post -> post.get("id").asLong()).toList();
	}

	static boolean hasMore(JsonNode page) {
		assertThat(page.get("hasMore").isBoolean()).isTrue();
		return page.get("hasMore").asBoolean();
	}

	static void assertUnauthorized(String reason, HttpResponse<String> response) {
		assertThat(response.statusCode()).as(reason).isEqualTo(401);
		assertThat(response.body()).as(reason).isEmpty();
	}

	// ---- DB とフォルダーを見る・変える ----

	void rename(String loginId, String name) {
		assertThat(db.sql("update users set name = ? where login_id = ?").params(name, loginId).update()).isOne();
	}

	/** はな（架空）さんの、写真の無い投稿を直接入れ、番号を古い順に返す。日時は、番号と逆の順にする。 */
	List<Long> insertPosts(int count) {
		List<Long> ids = new ArrayList<>();
		for (int i = 1; i <= count; i++) {
			ids.add(db.sql("""
					insert into posts (user_id, dish_name, body, created_at)
					values (?, ?, ?, now() - make_interval(hours => ?)) returning id
					""").params(userId(ID), "料理" + i, "感想" + i, i).query(Long.class).single());
		}
		return ids;
	}

	/** 写真の行だけを直接入れ、写真の番号を position の順に返す。番号の大小は、position と逆の順にする。 */
	List<Long> insertImages(long postId, int count) {
		List<Long> ids = new ArrayList<>();
		for (int position = count; position >= 1; position--) {
			ids.addFirst(insertImage(postId, position));
		}
		return ids;
	}

	long insertImage(long postId, int position) {
		return db.sql("insert into post_images (post_id, path, position) values (?, ?, ?) returning id")
			.params(postId, "test-" + postId + "-" + position + ".jpg", position)
			.query(Long.class)
			.single();
	}

	int postCount() {
		return db.sql("select count(*) from posts").query(Integer.class).single();
	}

	int imageCount() {
		return db.sql("select count(*) from post_images").query(Integer.class).single();
	}

	/** 保存先と、そのまわりにある全部のファイル。 */
	static List<Path> savedFiles() throws IOException {
		try (Stream<Path> files = Files.walk(PHOTO_AREA)) {
			return files.filter(Files::isRegularFile).toList();
		}
	}

	static void deleteSavedFiles() throws IOException {
		for (Path file : savedFiles()) {
			Files.delete(file);
		}
	}

	/** 投稿の行も、写真の行も、ファイルも無い。 */
	void assertNothingSaved() throws IOException {
		assertThat(postCount()).as("投稿の行").isZero();
		assertThat(savedFiles()).as("ファイル").isEmpty();
		assertThat(imageCount()).as("写真の行").isZero();
	}

	// ---- ログを見る ----

	List<JsonNode> requestLines(int linesBefore) throws IOException {
		return eventLines(linesBefore, "request");
	}

	/** ファイルのログのうち、linesBefore 行より後の、その出来事の行。 */
	List<JsonNode> eventLines(int linesBefore, String event) throws IOException {
		return logLines().stream()
			.skip(linesBefore)
			.map(JSON::readTree)
			.filter(line -> line.has("event") && line.get("event").asString().equals(event))
			.toList();
	}

	void assertNotLogged(CapturedOutput output, int linesBefore, String... words) throws IOException {
		assertThat(output.getAll()).doesNotContain(words);
		assertThat(String.join("\n", logLines().stream().skip(linesBefore).toList())).doesNotContain(words);
	}

}
