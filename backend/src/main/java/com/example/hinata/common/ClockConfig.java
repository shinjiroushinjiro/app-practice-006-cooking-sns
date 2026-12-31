package com.example.hinata.common;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 今の時刻を知る時計。日付が変わる所を、テストで好きな時刻にして確かめられるように、外から渡す。 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

}
