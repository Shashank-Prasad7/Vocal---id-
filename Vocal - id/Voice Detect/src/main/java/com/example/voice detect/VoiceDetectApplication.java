package com.example.voicedetect;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@SpringBootApplication
public class VoiceDetectApplication {

    public static void main(String[] args) {
        SpringApplication.run(VoiceDetectApplication.class, args);
        System.out.println("🎙️  Voice Language Detector Started");
        System.out.println("📍 API Endpoint: http://localhost:8080/api/detect");
        System.out.println("🌐 Supported Languages: English, German, Spanish");
    }

    @Bean
    public WebMvcConfigurer corsConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addCorsMappings(CorsRegistry registry) {
                registry.addMapping("/api/**")
                        .allowedOrigins("*")
                        .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                        .allowedHeaders("*")
                        .maxAge(3600);
            }
        };
    }
}