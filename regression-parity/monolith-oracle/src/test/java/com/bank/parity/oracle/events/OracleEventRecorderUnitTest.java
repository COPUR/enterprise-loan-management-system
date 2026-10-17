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

    /**
     * AC-01: the AmanahFi Account registers plain objects (no DomainEvent interface, no eventType); they are recorded
     * as registered under their simple class name, with the bean view of their fields and the monolith Money's scale.
     */
    @Test
    void plainRegisteredObjectsAreRecordedUnderTheirSimpleClassNameWithTheirBeanView() throws Exception {
        // the event objects the AmanahFi Account registers (Account itself is not named here: javac would read its
        // JPA annotations, which the test classpath does not carry)
        List<Object> afterCreate = List.of(new com.amanahfi.accounts.domain.account.AccountCreatedEvent("ACC-1B2C3D4E", "CUST-1",
                com.amanahfi.accounts.domain.account.AccountType.CURRENT, "AED"));
        List<Object> afterDeposit = List.of(afterCreate.get(0), new com.amanahfi.accounts.domain.account.MoneyDepositedEvent(
                "ACC-1B2C3D4E", com.amanahfi.shared.domain.money.Money.of("1000", "AED"), "credit 1000.00"));

        recorder.recordRegistered("Account", "ACC-1B2C3D4E", afterCreate);
        recorder.recordRegistered("Account", "ACC-1B2C3D4E", afterDeposit);
        recorder.recordRegistered("Account", "ACC-1B2C3D4E", afterDeposit);   // nothing new

        assertThat(recorder.watermark()).isEqualTo(2);
        assertThat(recorder.since(0)).extracting(RecordedEvent::type).containsExactly("AccountCreatedEvent", "MoneyDepositedEvent");
        assertThat(recorder.since(0)).extracting(RecordedEvent::basis).containsOnly("registered");
        assertThat(recorder.since(0)).extracting(RecordedEvent::aggregateType).containsOnly("Account");
        assertThat(recorder.since(0)).extracting(RecordedEvent::aggregateId).containsOnly("ACC-1B2C3D4E");
        String created = BOOT_LIKE.writeValueAsString(recorder.since(0).get(0).payload());
        String deposited = BOOT_LIKE.writeValueAsString(recorder.since(1).get(0).payload());
        assertThat(created).contains("\"accountId\":\"ACC-1B2C3D4E\"").contains("\"customerId\":\"CUST-1\"")
                .contains("\"accountType\":\"CURRENT\"").contains("\"currency\":\"AED\"");
        assertThat(deposited).contains("\"amount\":{\"amount\":1000.00,\"currency\":\"AED\"").contains("\"description\":\"credit 1000.00\"");
    }
}
