package com.example.hinata;

import java.util.UUID;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/** 使い捨ての DB。本物と同じく、表を作る利用者と、API の利用者（hinata_app）を分ける。 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	private static final String APP_PASSWORD = UUID.randomUUID().toString();

	@Bean
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:18.7"))
			.withEnv("APP_DB_PASSWORD", APP_PASSWORD)
			.withCopyFileToContainer(MountableFile.forHostPath("db/create-app-user.sh"),
					"/docker-entrypoint-initdb.d/create-app-user.sh");
	}

	@Bean
	DynamicPropertyRegistrar databaseProperties(PostgreSQLContainer postgres) {
		return (properties) -> {
			properties.add("spring.datasource.url", postgres::getJdbcUrl);
			properties.add("APP_DB_PASSWORD", () -> APP_PASSWORD);
			properties.add("DB_USER", postgres::getUsername);
			properties.add("DB_PASSWORD", postgres::getPassword);
		};
	}

	/** テストの準備と確かめに使う。わざと表を変えて失敗を起こすテストがあるので、表を作る利用者でつなぐ。 */
	@Bean
	JdbcClient ownerDb(PostgreSQLContainer postgres) {
		return JdbcClient.create(
				new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
	}

}
