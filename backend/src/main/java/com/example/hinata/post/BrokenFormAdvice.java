package com.example.hinata.post;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MultipartException;

/** 途中で切れた形など、文字とファイルに分けられない本文は 400。窓口に入る前に起きるので、ここで受ける。 */
@RestControllerAdvice
class BrokenFormAdvice {

	private static final Logger log = LoggerFactory.getLogger(BrokenFormAdvice.class);

	/** 例外の文には送られた中身が入りうるので、書かない。 */
	@ExceptionHandler(MultipartException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	void brokenForm() {
		log.atWarn().addKeyValue("event", "input_refused").addKeyValue("fields", "form").log("本文の形が壊れている");
	}

}
