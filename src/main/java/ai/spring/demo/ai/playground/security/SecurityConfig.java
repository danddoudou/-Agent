package ai.spring.demo.ai.playground.security;

import ai.spring.demo.ai.playground.persistence.AccountMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.security.web.server.authentication.logout.*;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.session.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.nio.charset.StandardCharsets;
import ai.spring.demo.ai.playground.operations.ApiErrors;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    @Bean ReactiveUserDetailsService userDetailsService(AccountMapper mapper) {
        return username -> Mono.fromCallable(() -> mapper.findByUsername(username))
                .subscribeOn(Schedulers.boundedElastic())
                .filter(AccountMapper.Account::enabled)
                .switchIfEmpty(Mono.error(new UsernameNotFoundException("Invalid credentials")))
                // Principal 的名称是数据库用户 ID，不能由请求参数 customerId 覆盖。
                .map(account -> User.withUsername(account.userId()).password(account.passwordHash())
                        .roles(account.role()).build());
    }

    @Bean WebSessionIdResolver webSessionIdResolver(@Value("${app.security.secure-cookies:false}") boolean secure) {
        CookieWebSessionIdResolver resolver=new CookieWebSessionIdResolver();
        resolver.setCookieName("AS_SESSION");
        resolver.addCookieInitializer(builder -> { builder.httpOnly(true).sameSite("Strict"); if(secure) builder.secure(true); });
        return resolver;
    }

    @Bean SecurityWebFilterChain securityFilterChain(ServerHttpSecurity http) {
        var repository=new WebSessionServerSecurityContextRepository();
        return http
                .securityContextRepository(repository)
                .authorizeExchange(auth -> auth
                        .pathMatchers(HttpMethod.GET,"/","/assets/**","/favicon.ico","/api/auth/csrf").permitAll()
                        .pathMatchers(HttpMethod.POST,"/api/auth/login").permitAll()
                        .pathMatchers(HttpMethod.GET,"/actuator/health","/actuator/health/**").permitAll()
                        .pathMatchers("/actuator/metrics","/actuator/metrics/**").hasRole("SUPPORT")
                        .pathMatchers("/api/support/**").hasRole("SUPPORT")
                        .pathMatchers("/api/orders","/api/orders/**","/api/tickets/**","/api/assistant/**","/api/chat-sessions","/api/chat-sessions/**").hasRole("CUSTOMER")
                        .pathMatchers("/api/auth/me","/api/auth/logout").authenticated()
                        .anyExchange().denyAll())
                .csrf(csrf -> csrf.accessDeniedHandler((exchange,exception)->ApiErrors.write(exchange,
                    new ApiErrors.Failure(403,"CSRF_INVALID","安全令牌已失效，请刷新后重试。",false))))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((exchange,exception) -> error(exchange,401,"请先登录"))
                        .accessDeniedHandler((exchange,exception) -> error(exchange,403,"无权执行此操作")))
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(form -> form.loginPage("/api/auth/login")
                        .securityContextRepository(repository)
                        .authenticationSuccessHandler((web,auth) -> { web.getExchange().getResponse().setStatusCode(HttpStatus.NO_CONTENT); return web.getExchange().getResponse().setComplete(); })
                        .authenticationFailureHandler((web,exception) -> error(web.getExchange(),401,"用户名或密码错误")))
                .logout(logout -> logout
                        .requiresLogout(ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST,"/api/auth/logout"))
                        .logoutHandler(new DelegatingServerLogoutHandler(new SecurityContextServerLogoutHandler(),new WebSessionServerLogoutHandler()))
                        .logoutSuccessHandler((web,auth) -> { web.getExchange().getResponse().setStatusCode(HttpStatus.NO_CONTENT); return web.getExchange().getResponse().setComplete(); }))
                .build();
    }

    private static Mono<Void> error(ServerWebExchange exchange,int status,String message) {
        return ApiErrors.write(exchange,new ApiErrors.Failure(status,status==401 ? "UNAUTHENTICATED" : "FORBIDDEN",message,false));
    }

    /** Dedicated machine credential; never accepts business user passwords or grants business access. */
    @Bean @org.springframework.core.annotation.Order(0)
    SecurityWebFilterChain prometheusSecurity(ServerHttpSecurity http,@Value("${app.operations.metrics-token:}") String token) {
        return http.securityMatcher(ServerWebExchangeMatchers.pathMatchers("/actuator/prometheus"))
            .securityContextRepository(org.springframework.security.web.server.context.NoOpServerSecurityContextRepository.getInstance())
            .authenticationManager(auth->{
                boolean valid=token.length()>=32 && "metrics".equals(auth.getName())
                    && java.security.MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),String.valueOf(auth.getCredentials()).getBytes(StandardCharsets.UTF_8));
                return valid ? Mono.just(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(
                    "metrics","",java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_METRICS"))))
                    : Mono.error(new org.springframework.security.authentication.BadCredentialsException("Invalid metrics credentials"));
            })
            .authorizeExchange(auth->auth.pathMatchers(HttpMethod.GET,"/actuator/prometheus").hasRole("METRICS").anyExchange().denyAll())
            .csrf(csrf->csrf.accessDeniedHandler((exchange,error)->ApiErrors.write(exchange,ApiErrors.http(403))))
            .httpBasic(basic->basic.authenticationEntryPoint((exchange,error)->ApiErrors.write(exchange,ApiErrors.http(401))))
            .exceptionHandling(errors->errors.authenticationEntryPoint((exchange,error)->ApiErrors.write(exchange,ApiErrors.http(401)))
                .accessDeniedHandler((exchange,error)->ApiErrors.write(exchange,ApiErrors.http(403))))
            .formLogin(ServerHttpSecurity.FormLoginSpec::disable).logout(ServerHttpSecurity.LogoutSpec::disable).build();
    }
}
