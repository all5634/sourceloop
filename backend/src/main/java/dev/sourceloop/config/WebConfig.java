package dev.sourceloop.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 扩展从 chrome-extension://<id> 发请求，属于跨域，必须显式放行。
 *
 * 这里用 allowedOriginPatterns 而不是 allowedOrigins：扩展 ID 由安装路径决定，
 * 现在还不固定（manifest 里加 key 之后才能固定），所以只能按前缀放行。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns("chrome-extension://*", "http://localhost:*", "http://127.0.0.1:*")
                .allowedMethods("GET", "POST", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }
}
