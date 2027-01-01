package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Object;
import tools.jackson.databind.JsonNode;

/** 写真の置き場を S3 にした時。S3 のにせもの（S3Mock）を使い、AWS にはつながない。 */
class PhotoS3Tests extends PostApiTestSupport {

	private static final String BUCKET = "test-himitsu-bucket";

	/** にせものに送るだけの、意味の無い値。 */
	private static final String DUMMY_KEY = "dummy-himitsu";

	/** 画面があきらめるまでの時間（frontend/src/api/session.ts）。これより後に返すと、消えたのに失敗と出る。 */
	private static final Duration SCREEN_WAITS = Duration.ofSeconds(15);

	// テストが全部終わると、Testcontainers が片付ける
	private static final GenericContainer<?> S3 = new GenericContainer<>(DockerImageName.parse("adobe/s3mock:5.2.3"))
		.withEnv("COM_ADOBE_TESTING_S3MOCK_STORE_INITIAL_BUCKETS", BUCKET)
		.withExposedPorts(9090)
		.waitingFor(Wait.forHttp("/").forPort(9090));

	private static S3Client s3;

	@DynamicPropertySource
	static void useS3(DynamicPropertyRegistry registry) {
		S3.start();
		String address = "http://127.0.0.1:" + S3.getMappedPort(9090);
		s3 = S3Client.builder()
			.endpointOverride(URI.create(address))
			.region(Region.AP_SOUTHEAST_2)
			.credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(DUMMY_KEY, DUMMY_KEY)))
			.httpClient(UrlConnectionHttpClient.create())
			.build();
		registry.add("app.photo-storage", () -> "s3");
		registry.add("app.photo-bucket", () -> BUCKET);
		// 本体は、つなぐ先・地域・認証を、AWS SDK の決まった場所から読む。本物の AWS には向かない
		System.setProperty("aws.endpointUrlS3", address);
		System.setProperty("aws.region", "ap-southeast-2");
		System.setProperty("aws.accessKeyId", DUMMY_KEY);
		System.setProperty("aws.secretAccessKey", DUMMY_KEY);
	}

	@BeforeEach
	void emptyBucket() {
		for (String name : names()) {
			s3.deleteObject(request -> request.bucket(BUCKET).key(name));
		}
	}

	@Test
	void 写真はS3だけに保存されログインした人が見られ投稿を消すとその写真だけが消える() throws Exception {
		createdPost(ken, DISH, BODY, PHOTO);
		List<String> others = names();
		JsonNode created = createdPost(hana, DISH, BODY, PHOTO, PHOTO);
		long id = created.get("id").asLong();
		List<Long> images = imageIdsOf(created);

		assertThat(names()).hasSize(3).containsAll(others).allMatch(name -> name.matches("[0-9a-f-]{36}\\.jpg"));
		assertThat(savedFiles()).as("フォルダーには書かない").isEmpty();
		for (long image : images) {
			HttpResponse<byte[]> response = getImage(image, ken);
			assertThat(response.statusCode()).isEqualTo(200);
			assertThat(response.headers().firstValue("Content-Type")).hasValue("image/jpeg");
			assertThat(response.body()).isEqualTo(s3.getObjectAsBytes(request -> request.bucket(BUCKET)
				.key(nameOf(image))).asByteArray());
			assertUnauthorized("ログインしていない", get(IMAGES + image));
		}

		// 他人の投稿は消せず、写真も残る
		assertThat(delete(ken, id).statusCode()).isEqualTo(403);
		assertThat(names()).hasSize(3);

		assertThat(delete(hana, id).statusCode()).isEqualTo(204);
		assertThat(names()).isEqualTo(others);
	}

	@Test
	void S3に無い写真は404になり投稿は消せる() throws Exception {
		JsonNode created = createdPost(hana, DISH, BODY, PHOTO);
		long image = imageIdsOf(created).getFirst();
		emptyBucket();
		int linesBefore = logLines().size();

		assertThat(getImage(image, hana).statusCode()).isEqualTo(404);
		assertThat(delete(hana, created.get("id").asLong()).statusCode()).isEqualTo(204);

		assertThat(eventLines(linesBefore, "photo_delete_failed")).isEmpty();
	}

	@Test
	void S3が止まったら投稿も表示も500になり行は残らず片付けられない写真の名前だけがログに残る(CapturedOutput output) throws Exception {
		JsonNode before = createdPost(hana, DISH, BODY, PHOTO);
		List<String> saved = names();
		int linesBefore = logLines().size();
		HttpResponse<String> post;
		HttpResponse<byte[]> image;

		pause();
		try {
			post = postForm(form(DISH, BODY).photo(PHOTO).photo(PHOTO), bearer(hana));
			image = getImage(imageIdsOf(before).getFirst(), hana);
		}
		finally {
			resume();
		}

		assertThat(post.statusCode()).isEqualTo(500);
		assertThat(post.body()).doesNotContain(BUCKET, "Exception", "amazon");
		assertThat(image.statusCode()).as("無い写真（404）と取り違えない").isEqualTo(500);
		assertThat(postCount()).isOne();
		assertThat(imageCount()).isOne();
		assertThat(names()).containsAll(saved);
		assertThat(eventLines(linesBefore, "failure")).hasSize(2);
		// 止まっている間に送った写真は、後から S3 に残ることがある
		assertThat(eventLines(linesBefore, "photo_cleanup_failed")).singleElement()
			.satisfies(line -> assertThat(line.get("file").asString()).matches("[0-9a-f-]{36}\\.jpg"));
		assertNotLogged(output, linesBefore, BUCKET, DUMMY_KEY);
	}

	@Test
	void S3が止まっていても投稿は画面が待つ間に消え残った写真がログに残る(CapturedOutput output) throws Exception {
		long id = createdPost(hana, DISH, BODY, PHOTO, PHOTO, PHOTO, PHOTO).get("id").asLong();
		int linesBefore = logLines().size();
		HttpResponse<String> response;
		Duration waited;

		pause();
		try {
			Instant start = Instant.now();
			response = delete(hana, id);
			waited = Duration.between(start, Instant.now());
		}
		finally {
			resume();
		}

		assertThat(response.statusCode()).isEqualTo(204);
		assertThat(waited).isLessThan(SCREEN_WAITS);
		assertThat(postCount()).isZero();
		assertThat(eventLines(linesBefore, "photo_delete_failed")).hasSize(4);
		assertNotLogged(output, linesBefore, BUCKET, DUMMY_KEY);
	}

	private HttpResponse<String> delete(String token, long id) throws Exception {
		return send(HttpRequest.newBuilder(uri(POSTS + "/" + id)).DELETE(), bearer(token));
	}

	private String nameOf(long image) {
		return db.sql("select path from post_images where id = ?").param(image).query(String.class).single();
	}

	private static List<String> names() {
		return s3.listObjectsV2(request -> request.bucket(BUCKET)).contents().stream().map(S3Object::key).toList();
	}

	/** つながるが、返事が来ない形にする。 */
	private static void pause() {
		S3.getDockerClient().pauseContainerCmd(S3.getContainerId()).exec();
	}

	private static void resume() {
		S3.getDockerClient().unpauseContainerCmd(S3.getContainerId()).exec();
	}

}
