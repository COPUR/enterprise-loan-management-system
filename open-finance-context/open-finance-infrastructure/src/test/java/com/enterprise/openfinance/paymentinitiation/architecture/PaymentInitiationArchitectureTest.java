package com.enterprise.openfinance.paymentinitiation.architecture;

import com.enterprise.openfinance.paymentinitiation.application.PaymentInitiationService;
import com.enterprise.openfinance.paymentinitiation.infrastructure.event.TransactionalOutboxPaymentEventAdapter;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("architecture")
class PaymentInitiationArchitectureTest {

    private static final String ROOT = "com.enterprise.openfinance.paymentinitiation";
    private static final JavaClasses CLASSES = new ClassFileImporter().importPackages(ROOT);
    private static final String RETRYABLE = "org.springframework.resilience.annotation.Retryable";

    private static final DescribedPredicate<JavaMethod> JOIN_CALLER_TRANSACTION =
            DescribedPredicate.describe(
                    "join the caller's transaction (@Transactional(propagation = MANDATORY))",
                    method -> method.tryGetAnnotationOfType(Transactional.class)
                            .map(transactional -> transactional.propagation() == Propagation.MANDATORY)
                            .orElse(false)
            );

    @Test
    void domainMustRemainFrameworkAndInfrastructureIndependent() {
        noClasses()
                .that().resideInAPackage(ROOT + ".domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "jakarta.persistence..",
                        "org.apache.kafka..",
                        ROOT + ".application..",
                        ROOT + ".infrastructure.."
                )
                .check(CLASSES);
    }

    @Test
    void applicationMustDependOnPortsInsteadOfInfrastructureAdapters() {
        noClasses()
                .that().resideInAPackage(ROOT + ".application..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".infrastructure..")
                .check(CLASSES);
    }

    @Test
    void inboundAdaptersMustNotReachPersistenceOrMessagingAdaptersDirectly() {
        noClasses()
                .that().resideInAPackage(ROOT + ".infrastructure.rest..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + ".infrastructure.persistence..",
                        ROOT + ".infrastructure.messaging..",
                        ROOT + ".infrastructure.event..",
                        ROOT + ".infrastructure.cache.."
                )
                .check(CLASSES);
    }

    @Test
    void inputAndOutputPortsMustBeInterfaces() {
        classes()
                .that().resideInAnyPackage(ROOT + ".domain.port.in..", ROOT + ".domain.port.out..")
                .should().beInterfaces()
                .check(CLASSES);
    }

    @Test
    void persistenceModelsMustRemainOutsideTheDomain() {
        classes()
                .that().haveSimpleNameEndingWith("JpaEntity")
                .should().resideInAPackage(ROOT + ".infrastructure.persistence..")
                .check(CLASSES);
    }

    @Test
    void aggregateAndOutboxWritesMustShareOneMandatoryTransaction() throws Exception {
        Method useCase = PaymentInitiationService.class.getMethod(
                "submitPayment",
                com.enterprise.openfinance.paymentinitiation.domain.command.SubmitPaymentCommand.class
        );
        Method outboxWrite = TransactionalOutboxPaymentEventAdapter.class.getMethod(
                "publishSubmitted",
                com.enterprise.openfinance.paymentinitiation.domain.event.PaymentSubmittedEvent.class
        );

        assertThat(useCase.getAnnotation(Transactional.class)).isNotNull();
        assertThat(outboxWrite.getAnnotation(Transactional.class).propagation())
                .isEqualTo(Propagation.MANDATORY);
    }

    /**
     * A MANDATORY participant runs inside a transaction it does not own. After a failed statement
     * PostgreSQL aborts that transaction, so an in-method retry can only repeat the failure while it
     * holds the connection and the advisory lock; the whole transaction is the unit of recovery.
     */
    @Test
    void mandatoryTransactionParticipantsMustNotRetryInsideCallerTransaction() {
        noMethods()
                .that(JOIN_CALLER_TRANSACTION)
                .should().beAnnotatedWith(RETRYABLE)
                .because("the caller's transaction is the unit of recovery (HLD § 8); retries belong "
                        + "at the client idempotency key or the Kafka retry topics (HLD § 14.1)")
                .check(CLASSES);
    }
}
