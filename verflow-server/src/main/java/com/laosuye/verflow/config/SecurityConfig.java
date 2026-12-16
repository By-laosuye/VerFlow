package com.laosuye.verflow.config;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * JWT 请求头认证安全配置。登录态不依赖 HTTP Session 或浏览器 Cookie。
 *
 * @author laosuye
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            RestAuthenticationEntryPoint restAuthenticationEntryPoint) throws Exception {
        return http
                // Bearer Token 不由浏览器自动携带，关闭 CSRF 并禁止创建服务端 Session。
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exception -> exception.authenticationEntryPoint(restAuthenticationEntryPoint))
                .authorizeHttpRequests(authorize -> authorize
                        // SSE 推送在异步派发阶段不会重新携带 SecurityContext，首次请求已完成认证。
                        // 统一错误响应 forward 到 /error 时是 FORWARD 派发，同样无 SecurityContext，需要一并放行，
                        // 否则一次正常的 SSE 断连会放大成 Access Denied 刷屏。
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR,
                                DispatcherType.FORWARD).permitAll()
                        .requestMatchers("/api/health", "/api/auth/login", "/error")
                        .permitAll()
                        .anyRequest().authenticated())
                .httpBasic(httpBasic -> httpBasic.disable())
                .formLogin(formLogin -> formLogin.disable())
                .logout(logout -> logout.disable())
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
