package com.bank.parity.oracle.events;

import com.bank.customer.domain.CustomerCreditReservedEvent;
import com.bank.loan.domain.LoanCreatedEvent;
import com.bank.loan.domain.LoanApprovedEvent;
import com.bank.loan.domain.LoanId;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The recorder's two rules without Spring: payload shape (money scale, no volatile fields) and tail tracking. */
class OracleEventRecorderUnitTest {

    private static final ObjectMapper BOOT_LIKE = JsonMapper.builder().addModule(new JavaTimeModule()).build();
    private final OracleEventRecorder recorder = new OracleEventRecorder(BOOT_LIKE);

    @Test
    void payloadKeepsMoneyScaleAndDropsTheVolatileFields() throws Exception {
        recorder.onPublished(new CustomerCreditReservedEvent(CustomerId.of("CUST-1"), Money.usd(new BigDecimal("100"))));

        RecordedEvent e = recorder.since(0).get(0);
        String json = BOOT_LIKE.writeValueAsString(e.payload());
        assertThat(e.seq()).isEqualTo(1);
        assertThat(e.basis()).isEqualTo("published");
        assertThat(e.type()).isEqualTo("CustomerCreditReservedEvent");
        assertThat(e.aggregateType()).isEqualTo("Customer");
        assertThat(e.aggregateId()).isEqualTo("CUST-1");
        assertThat(json).contains("\"amount\":100.00").contains("\"currency\":\"USD\"")
                .doesNotContain("eventId").doesNotContain("occurredOn").doesNotContain("\"empty\"");
    }

    @Test
    void registeredEventsAreRecordedOncePerPositionEvenWhenTheAggregateIsSavedAgain() {
        LoanId loanId = LoanId.of("LOAN-1");
        CustomerId customerId = CustomerId.of("CUST-1");
        List<DomainEvent> afterCreate = List.of(new LoanCreatedEvent(loanId, customerId, Money.usd(BigDecimal.TEN)));
        List<DomainEvent> afterApprove = List.of(afterCreate.get(0), new LoanApprovedEvent(loanId, customerId, Money.usd(BigDecimal.TEN)));

        recorder.recordRegistered("Loan", "LOAN-1", afterCreate);
        recorder.recordRegistered("Loan", "LOAN-1", afterCreate);   // same list saved twice: nothing new
        recorder.recordRegistered("Loan", "LOAN-1", afterApprove);

        assertThat(recorder.watermark()).isEqualTo(2);
        assertThat(recorder.since(0)).extracting(RecordedEvent::type).containsExactly("LoanCreatedEvent", "LoanApprovedEvent");
        assertThat(recorder.since(0)).extracting(RecordedEvent::seq).containsExactly(1L, 2L);
        assertThat(recorder.since(1)).extracting(RecordedEvent::type).containsExactly("LoanApprovedEvent");
        assertThat(recorder.since(2)).isEmpty();
        assertThat(recorder.since(0)).extracting(RecordedEvent::basis).containsOnly("registered");
    }
}
