package com.ledger.api.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI ledgerOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Ledger API")
                .version("v1")
                .description("""
                        원장(Ledger) API: 원장 조회, 예치금 충전·결산 정리 분개 기록, 역분개, 기간 마감.
                        /internal/ledger/** 는 backend 전용 내부 API 다 (gateway 로는 열려 있지 않다).

                        구조와 설계 규칙은 저장소 루트의 architecture.md 를 참고한다.
                        요청/응답은 WebRequest → AppRequest → 도메인 → AppResponse → WebResponse 순으로 변환된다.
                        """)
                .license(new License().name("Unlicensed")));
    }
}
