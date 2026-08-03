package com.enterprise.openfinance.domain.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@Tag("architecture")
class OpenFinanceDomainArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .importPackages("com.enterprise.openfinance");

    @Test
    void domainMustRemainIndependentOfFrameworksAndOuterLayers() {
        noClasses()
                .that().resideInAPackage("com.enterprise.openfinance..domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "jakarta.persistence..",
                        "org.apache.kafka..",
                        "com.enterprise.openfinance..application..",
                        "com.enterprise.openfinance..infrastructure.."
                )
                .because("domain behavior must remain portable and dependency-inverted")
                .check(CLASSES);
    }
}
