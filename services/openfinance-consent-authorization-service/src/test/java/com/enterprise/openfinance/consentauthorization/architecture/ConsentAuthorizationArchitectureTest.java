package com.enterprise.openfinance.consentauthorization.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Hexagonal boundaries of the consent service as an automated gate (outbox HLD section 23.1; DDD principles
 * section 1: a rule violation must fail a gate, section 3 rules 1 to 5, section 10 Definition of Done). The rules
 * mirror {@code PaymentInitiationArchitectureTest} and cover both hexagons of this deployable: consent and
 * authorization, and the internal JWT lifecycle ({@code jwtlifecycle}). Production classes only; tests may wire
 * adapters freely. No rule is frozen and no ADR-015 exception is needed: the service has no known violation.
 */
@Tag("architecture")
class ConsentAuthorizationArchitectureTest {

    private static final String ROOT = "com.enterprise.openfinance.consentauthorization";
    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);

    @Test
    void domainMustRemainFrameworkAndInfrastructureIndependent() {
        noClasses()
                .that().resideInAPackage(ROOT + "..domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "jakarta.persistence..",
                        "org.hibernate..",
                        "org.apache.kafka..",
                        ROOT + "..application..",
                        ROOT + "..infrastructure..")
                .because("the domain holds business invariants only (DDD principles section 3 rule 1)")
                .check(CLASSES);
    }

    @Test
    void applicationMustDependOnPortsInsteadOfInfrastructureAdapters() {
        noClasses()
                .that().resideInAPackage(ROOT + "..application..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + "..infrastructure..")
                .because("application services depend only on domain ports (DDD principles section 3 rule 3)")
                .check(CLASSES);
    }

    @Test
    void inboundAdaptersMustNotReachPersistenceOrMessagingAdaptersDirectly() {
        noClasses()
                .that().resideInAPackage(ROOT + "..infrastructure.rest..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + "..infrastructure.persistence..",
                        ROOT + "..infrastructure.event..")
                .because("controllers call input ports, never repositories or messaging adapters "
                        + "(DDD principles section 3 rule 4)")
                .check(CLASSES);
    }

    @Test
    void inputAndOutputPortsMustBeInterfaces() {
        classes()
                .that().resideInAnyPackage(ROOT + "..domain.port.in..", ROOT + "..domain.port.out..")
                .should().beInterfaces()
                .check(CLASSES);
    }

    @Test
    void persistenceModelsMustRemainInPersistenceAdapters() {
        classes()
                .that().haveSimpleNameEndingWith("JpaEntity")
                .or().areAnnotatedWith("jakarta.persistence.Entity")
                .should().resideInAPackage(ROOT + "..infrastructure.persistence..")
                .because("persistence entities and schema mappings stay infrastructure (DDD principles section 3 "
                        + "rule 5)")
                .check(CLASSES);
    }
}
