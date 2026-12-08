package ai.spring.demo.ai.playground.operations;

import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.boot.web.reactive.function.client.WebClientCustomizer;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import io.netty.channel.ChannelOption;
import reactor.core.publisher.Mono;
import java.time.Duration;

@Configuration
public class ModelHttpConfiguration {
    @Bean RestClientCustomizer modelRestClient(
            @Value("${spring.http.client.connect-timeout:5s}") Duration connect,
            @Value("${spring.http.client.read-timeout:35s}") Duration read) {
        return builder->{
            var factory=new JdkClientHttpRequestFactory(java.net.http.HttpClient.newBuilder().connectTimeout(connect).build());
            factory.setReadTimeout(read);
            builder.requestFactory(factory).defaultStatusHandler(HttpStatusCode::isError,(request,response)-> {
                throw new ApiErrors.ChatFailure(ApiErrors.provider(response.getStatusCode().value()));
            });
        };
    }
    @Bean WebClientCustomizer modelWebClient(
            @Value("${spring.http.client.connect-timeout:5s}") Duration connect,
            @Value("${spring.http.client.read-timeout:35s}") Duration read) {
        return builder->builder.clientConnector(new ReactorClientHttpConnector(reactor.netty.http.client.HttpClient.create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS,Math.toIntExact(connect.toMillis())).responseTimeout(read)))
            .filter((request,next)->next.exchange(request).flatMap(response->response.statusCode().isError()
                ? response.releaseBody().then(Mono.error(new ApiErrors.ChatFailure(ApiErrors.provider(response.statusCode().value()))))
                : Mono.just(response)));
    }
}
