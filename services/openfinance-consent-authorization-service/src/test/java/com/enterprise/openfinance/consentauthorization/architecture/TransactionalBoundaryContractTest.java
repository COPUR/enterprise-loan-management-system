package com.enterprise.openfinance.consentauthorization.architecture;

import com.enterprise.openfinance.consentauthorization.application.AuthorizationCodePkceService;
import com.enterprise.openfinance.consentauthorization.application.ConsentExpiryService;
import com.enterprise.openfinance.consentauthorization.application.ConsentManagementService;
import com.enterprise.openfinance.consentauthorization.domain.command.AuthorizeWithPkceCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.command.ExchangeAuthorizationCodeCommand;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.exception.ConsentAccessDeniedException;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.infrastructure.event.TransactionalOutboxConsentEventAdapter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionAttribute;

import java.lang.reflect.Method;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the transaction boundaries the persistence guarantees rest on (outbox HLD section 23.1, ADR-015 decision
 * 8): pure reads are read-only, every command runs in one read-write transaction with its outbox row, and the
 * outbox adapter can only join an existing transaction. Attributes are resolved the way the runtime interceptor
 * resolves them (method, then class level), so a class-level {@code @Transactional} counts. Docker-free.
 */
@Tag("unit")
class TransactionalBoundaryContractTest {

    private final AnnotationTransactionAttributeSource source = new AnnotationTransactionAttributeSource();

    @Test
    void readPathsAreReadOnly() throws Exception {
        for (Method read : new Method[] {
                method(ConsentManagementService.class, "getConsent", String.class, ConsentRequester.class),
                method(ConsentManagementService.class, "listConsentsByCustomer", String.class, ConsentRequester.class)}) {
            TransactionAttribute attribute = attribute(read, ConsentManagementService.class);

            assertThat(attribute.isReadOnly()).as(read.getName() + " is read-only").isTrue();
            assertThat(attribute.getPropagationBehavior()).isEqualTo(TransactionAttribute.PROPAGATION_REQUIRED);
        }
    }

    @Test
    void mutatingUseCasesAreTransactional() throws Exception {
        assertReadWrite(method(ConsentManagementService.class, "createConsent",
                CreateConsentCommand.class, ConsentRequester.class), ConsentManagementService.class);
        assertReadWrite(method(ConsentManagementService.class, "revokeConsent",
                String.class, String.class, ConsentRequester.class), ConsentManagementService.class);
        assertReadWrite(method(ConsentExpiryService.class, "expireNextDueConsent"), ConsentExpiryService.class);
        assertReadWrite(method(AuthorizationCodePkceService.class, "authorize", AuthorizeWithPkceCommand.class),
                AuthorizationCodePkceService.class);
        assertReadWrite(method(AuthorizationCodePkceService.class, "exchange", ExchangeAuthorizationCodeCommand.class),
                AuthorizationCodePkceService.class);

        TransactionAttribute authorize = assertReadWrite(method(ConsentManagementService.class, "authorizeConsent",
                String.class, ConsentRequester.class), ConsentManagementService.class);
        assertThat(authorize.rollbackOn(new IllegalStateException("expired")))
                .as("an attempt past expiry keeps the EXPIRED transition and its fact")
                .isFalse();
        assertThat(authorize.rollbackOn(new ConsentAccessDeniedException()))
                .as("a denied authorize changes nothing")
                .isTrue();
    }

    /**
     * The share lock that orders a code exchange against a concurrent revoke (UAE-C27) lasts only as long as the
     * caller's transaction, so the check must join one and cannot start its own: a new caller without a
     * transaction fails fast instead of silently reopening the revoke-versus-issue window. Read-write, because a
     * read-only transaction cannot render the lock.
     */
    @Test
    void authorizationCodeCheckRequiresTheCallersReadWriteTransaction() throws Exception {
        TransactionAttribute attribute = attribute(method(ConsentManagementService.class, "canIssueAuthorizationCode",
                String.class, String.class, Set.class), ConsentManagementService.class);

        assertThat(attribute.getPropagationBehavior()).isEqualTo(TransactionAttribute.PROPAGATION_MANDATORY);
        assertThat(attribute.isReadOnly()).isFalse();
    }

    @Test
    void outboxRequiresExistingTransaction() throws Exception {
        TransactionAttribute attribute = attribute(
                method(TransactionalOutboxConsentEventAdapter.class, "publish", ConsentLifecycleEvent.class),
                TransactionalOutboxConsentEventAdapter.class);

        assertThat(attribute.getPropagationBehavior()).isEqualTo(TransactionAttribute.PROPAGATION_MANDATORY);
    }

    private TransactionAttribute assertReadWrite(Method method, Class<?> targetClass) {
        TransactionAttribute attribute = attribute(method, targetClass);
        assertThat(attribute.isReadOnly()).as(method.getName() + " is read-write").isFalse();
        assertThat(attribute.getPropagationBehavior())
                .as(method.getName() + " starts or joins a transaction")
                .isEqualTo(TransactionAttribute.PROPAGATION_REQUIRED);
        return attribute;
    }

    private TransactionAttribute attribute(Method method, Class<?> targetClass) {
        TransactionAttribute attribute = source.getTransactionAttribute(method, targetClass);
        assertThat(attribute).as(method.getName() + " is transactional").isNotNull();
        return attribute;
    }

    private static Method method(Class<?> type, String name, Class<?>... parameterTypes) throws NoSuchMethodException {
        return type.getMethod(name, parameterTypes);
    }
}
