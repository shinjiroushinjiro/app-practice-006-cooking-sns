package com.example.hinata.common;

import java.security.Principal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * ログインした人の番号を、記録係（RequestLogFilter）に渡す。記録係は一番外側にいて、
 * 行を書く時にはログインの情報がもう消えているので、呼び出しに番号を付けておく。
 */
@Configuration(proxyBeanMethods = false)
public class UserIdForLog implements WebMvcConfigurer {

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new HandlerInterceptor() {
			@Override
			public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
				Principal user = request.getUserPrincipal();
				// 利用者の番号（数字）の時だけ。ほかの文字は記録に書かない
				if (user != null && user.getName().matches("[0-9]{1,18}")) {
					request.setAttribute(RequestLogFilter.USER_ID, Long.valueOf(user.getName()));
				}
				return true;
			}
		});
	}

}
