package com.example.hinata.post;

import java.io.IOException;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/**
 * 写真を、S3 のバケットに置く。公開の時に使う。
 * 認証の値は、設定にもコードにも書かない。EC2 では、付けた IAM ロールの一時的な認証を、AWS SDK が自分で受け取る。
 */
@Component
@ConditionalOnProperty(name = "app.photo-storage", havingValue = "s3")
class PhotoBucket implements PhotoStorage, AutoCloseable {

	/** やり直しも含めた、1 回の保存・読み込みの上限。画面が待つ時間（投稿は 60 秒、表示は 15 秒）に収める。 */
	private static final Duration LIMIT = Duration.ofSeconds(10);

	/** 1 回の削除の上限。写真 4 枚の投稿を消す時に続けて待っても、画面が待つ 15 秒に収める。 */
	private static final Duration DELETE_LIMIT = Duration.ofSeconds(3);

	private final String bucket;

	private final S3Client s3;

	PhotoBucket(@Value("${app.photo-bucket}") String bucket) {
		Assert.hasText(bucket, "写真を S3 に置く時は、PHOTO_BUCKET にバケットの名前が要る");
		this.bucket = bucket;
		this.s3 = S3Client.builder()
			.httpClientBuilder(UrlConnectionHttpClient.builder().connectionTimeout(LIMIT).socketTimeout(LIMIT))
			.overrideConfiguration(settings -> settings.apiCallTimeout(LIMIT))
			.build();
	}

	@Override
	public void save(String name, byte[] bytes) throws IOException {
		try {
			this.s3.putObject(request -> request.bucket(this.bucket).key(name).contentType("image/jpeg"),
					RequestBody.fromBytes(bytes));
		}
		catch (SdkException ex) {
			throw failure(ex);
		}
	}

	@Override
	public void delete(String name) throws IOException {
		try {
			this.s3.deleteObject(request -> request.bucket(this.bucket)
				.key(name)
				.overrideConfiguration(settings -> settings.apiCallTimeout(DELETE_LIMIT)));
		}
		catch (SdkException ex) {
			throw failure(ex);
		}
	}

	@Override
	public byte[] read(String name) throws IOException {
		try {
			return this.s3.getObjectAsBytes(request -> request.bucket(this.bucket).key(name)).asByteArray();
		}
		catch (NoSuchKeyException ex) {
			return null;
		}
		catch (SdkException ex) {
			throw failure(ex);
		}
	}

	/** SDK の失敗は IOException ではないので、そのままだと、呼ぶ側の片付けや記録を通り抜ける。 */
	private static IOException failure(SdkException ex) {
		return new IOException("S3 の操作に失敗した", ex);
	}

	@Override
	public void close() {
		this.s3.close();
	}

}
