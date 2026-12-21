package com.ledger.api.controller.internal;

import com.ledger.api.controller.dto.ErrorWebResponse;
import com.ledger.api.controller.internal.dto.LedgerEventWebRequest;
import com.ledger.api.controller.internal.dto.RecordLedgerEventsWebRequest;
import com.ledger.api.controller.internal.dto.RecordedLedgerEventWebResponse;
import com.ledger.api.controller.ledger.dto.LedgerTransactionWebResponse;
import com.ledger.api.controller.ledger.dto.ReverseLedgerTransactionWebRequest;
import com.ledger.api.usecase.ledger.CompensateLedgerTransactionUseCase;
import com.ledger.api.usecase.ledger.RecordLedgerEventsUseCase;
import com.ledger.api.usecase.ledger.RegisterMemberAccountUseCase;
import com.ledger.api.usecase.ledger.ResetLedgerUseCase;
import com.ledger.api.usecase.ledger.dto.PostLedgerTransactionAppResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 서비스 간 내부 API. backend(회원·주문)만 부른다. gateway 에 라우트가 없어 board 같은 외부 클라이언트는 부를 수 없다.
 *
 * <p>backend 는 주문 트랜잭션을 커밋하기 전에 이벤트를 기록하고, 그 트랜잭션이 롤백되면 새로 기록된 거래를 보상 역분개한다.
 */
@Tag(name = "Ledger (internal)", description = "backend 전용 내부 API")
@RestController
@RequestMapping("/internal/ledger")
public class LedgerInternalController {

    private final RecordLedgerEventsUseCase recordUseCase;
    private final CompensateLedgerTransactionUseCase compensateUseCase;
    private final RegisterMemberAccountUseCase registerMemberAccountUseCase;
    private final ResetLedgerUseCase resetUseCase;
    private final boolean resetEnabled;

    public LedgerInternalController(RecordLedgerEventsUseCase recordUseCase,
                                    CompensateLedgerTransactionUseCase compensateUseCase,
                                    RegisterMemberAccountUseCase registerMemberAccountUseCase,
                                    ResetLedgerUseCase resetUseCase,
                                    @Value("${app.demo-data.enabled:false}") boolean resetEnabled) {
        this.recordUseCase = recordUseCase;
        this.compensateUseCase = compensateUseCase;
        this.registerMemberAccountUseCase = registerMemberAccountUseCase;
        this.resetUseCase = resetUseCase;
        this.resetEnabled = resetEnabled;
    }

    @Operation(summary = "업무 이벤트 기록",
            description = "이벤트들을 한 트랜잭션으로 기록한다. 같은 (eventType, eventId) 는 다시 기록하지 않고 기존 거래를 돌려준다 "
                    + "(created=false). 회원 예치금 부족·마감된 기간이면 아무것도 기록하지 않는다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "기록함 (이미 있던 이벤트 포함)"),
            @ApiResponse(responseCode = "400", description = "검증 실패, 기록할 수 없는 eventType, 분개 규칙에 맞지 않는 값",
                    content = @Content(schema = @Schema(implementation = ErrorWebResponse.class))),
            @ApiResponse(responseCode = "409", description = "회원 예치금 부족, 마감된 기간, 동시 기록",
                    content = @Content(schema = @Schema(implementation = ErrorWebResponse.class)))
    })
    @PostMapping("/events")
    public List<RecordedLedgerEventWebResponse> record(@Valid @RequestBody RecordLedgerEventsWebRequest request) {
        return recordUseCase.record(request.events().stream().map(LedgerEventWebRequest::toAppRequest).toList())
                .stream().map(RecordedLedgerEventWebResponse::from).toList();
    }

    @Operation(summary = "보상 역분개",
            description = "backend 트랜잭션이 롤백돼 남은 거래를 되돌린다. 주문 거래도 받는다. 처음이면 201, 이미 역분개했으면 200.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "역분개함"),
            @ApiResponse(responseCode = "200", description = "이미 역분개한 거래"),
            @ApiResponse(responseCode = "400", description = "역분개·마감 분개는 되돌릴 수 없음",
                    content = @Content(schema = @Schema(implementation = ErrorWebResponse.class))),
            @ApiResponse(responseCode = "404", description = "없는 거래",
                    content = @Content(schema = @Schema(implementation = ErrorWebResponse.class)))
    })
    @PostMapping("/transactions/{transactionId}/compensate")
    public ResponseEntity<LedgerTransactionWebResponse> compensate(
            @PathVariable long transactionId,
            @Valid @RequestBody(required = false) ReverseLedgerTransactionWebRequest request) {
        ReverseLedgerTransactionWebRequest body = request == null ? new ReverseLedgerTransactionWebRequest(null, null) : request;
        PostLedgerTransactionAppResponse result = compensateUseCase.compensate(body.toAppRequest(transactionId));
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(LedgerTransactionWebResponse.from(result.transaction()));
    }

    @Operation(summary = "회원 예치금 계정 생성", description = "회원 가입 때 부른다. 이미 있으면 아무것도 하지 않는다.")
    @ApiResponse(responseCode = "204", description = "계정이 있음")
    @PutMapping("/member-accounts/{memberId}")
    public ResponseEntity<Void> registerMemberAccount(@PathVariable long memberId) {
        registerMemberAccountUseCase.register(memberId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "원장 초기화 (데모 데이터)",
            description = "마감 기간, 거래·분개, 회원 예치금 계정을 지우고 시스템 계정 잔액을 0 으로 만든다. app.demo-data.enabled=false 면 404")
    @ApiResponse(responseCode = "204", description = "초기화함")
    @DeleteMapping("/data")
    public ResponseEntity<Void> reset() {
        if (!resetEnabled) {
            return ResponseEntity.notFound().build();
        }
        resetUseCase.reset();
        return ResponseEntity.noContent().build();
    }
}
